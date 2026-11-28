package com.ashley.blockmigrator;

import com.ashley.blockmigrator.migration.EncounterPolicy;
import com.ashley.blockmigrator.migration.compile.CompiledMigrationSet;
import com.ashley.blockmigrator.migration.compile.MigrationPackCompiler;
import com.ashley.blockmigrator.migration.compile.MigrationPackCompiler.CompileResult;
import com.ashley.blockmigrator.migration.compat.ChunkMigration;
import com.ashley.blockmigrator.migration.pack.MigrationPackLoader;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema.LoadedPack;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema.ParseError;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;

/**
 * Facade between the mod lifecycle/commands and the migration engine.
 *
 * <h2>Thread-safety model</h2>
 *
 * <ul>
 *   <li>The published migration set lives in an {@link AtomicReference}; publishing is an atomic
 *       replace of an immutable object. Chunk-loading threads snapshot it once per chunk and only
 *       ever read it.
 *   <li>Compilation (registry lookups, pack parsing) happens on the thread that triggers it
 *       (setup, server-about-to-start, /reload) — never on the load path.
 *   <li>If a reload fails validation, the previous set stays published (keep-old-on-failure), so
 *       a broken pack can never corrupt chunk loading.
 * </ul>
 */
public final class MigrationManager {
    public static final MigrationManager INSTANCE = new MigrationManager();

    private static final Logger LOGGER = BlockMigrator.LOGGER;

    private final AtomicReference<CompiledMigrationSet> published = new AtomicReference<>(null);
    /** Diagnostics of the last successful (or attempted) compile, for /list and /validate. */
    private volatile List<String> lastErrors = List.of();
    private volatile List<String> lastWarnings = List.of();
    private volatile List<ParseError> lastParseErrors = List.of();

    private MigrationManager() {}

    public CompiledMigrationSet current() {
        return published.get();
    }

    public boolean hasMigrationSet() {
        return current() != null;
    }

    // ------------------------------------------------------------------
    // lifecycle entry points
    // ------------------------------------------------------------------

    /**
     * Initial compile at mod setup. Runs before any world is opened; failures are logged but do
     * not abort mod loading (the mod is a migration tool, not a gameplay dependency).
     */
    public void compileAtSetup() {
        try {
            reload("mod setup");
        } catch (Exception e) {
            LOGGER.error("[BlockMigrator] initial migration compile failed; no migration will run", e);
        }
    }

    /**
     * Full rescan + recompile + atomic publish. Called at setup, at server-about-to-start (to
     * pick up pack edits between worlds), and by /blockmigrator reload.
     *
     * @param origin description of the trigger (for logs)
     * @return true when a new set was published
     */
    public synchronized boolean reload(String origin) {
        if (!Config.ENABLED.get()) {
            LOGGER.info("[BlockMigrator] migrations disabled in config; clearing published set ({})", origin);
            published.set(null);
            lastErrors = List.of("migrations disabled in config");
            return false;
        }
        // Seed the config dir from bundled packs (never overwrites user files), then scan.
        try {
            List<java.nio.file.Path> seeded = MigrationPackLoader.seedExternalDirFromBundled();
            if (!seeded.isEmpty()) {
                LOGGER.info("[BlockMigrator] seeded {} bundled migration pack(s) into config dir", seeded.size());
            }
        } catch (Exception e) {
            LOGGER.warn("[BlockMigrator] failed to seed bundled migration packs: {}", e.toString());
        }
        var scan = MigrationPackLoader.scan();
        List<LoadedPack> packs = MigrationPackLoader.resolveDuplicates(scan.packs());
        lastParseErrors = List.copyOf(scan.errors());
        for (ParseError err : scan.errors()) {
            LOGGER.warn("[BlockMigrator] {}", err);
        }

        Set<String> activeMods = ModList.get().getMods().stream()
                .map(net.neoforged.neoforgespi.language.IModInfo::getModId)
                .collect(Collectors.toSet());

        // Global-missing policy, resolved at compile time (registry validation included) so
        // the chunk-load hot path only ever reads precomputed values.
        EncounterPolicy globalPolicy = EncounterPolicy.parseLenient(Config.GLOBAL_MISSING_POLICY.get());
        if (globalPolicy == null) {
            LOGGER.warn("[BlockMigrator] invalid globalMissingPolicy '{}' in config; using REPORT",
                    Config.GLOBAL_MISSING_POLICY.get());
            globalPolicy = EncounterPolicy.REPORT;
        }
        BlockStateTag globalFallbackTag = null;
        if (globalPolicy == EncounterPolicy.REPLACE_WITH_FALLBACK) {
            ResourceLocation rl = ResourceLocation.tryParse(Config.GLOBAL_MISSING_FALLBACK.get());
            if (rl == null || BuiltInRegistries.BLOCK.getOptional(rl).isEmpty()) {
                LOGGER.warn("[BlockMigrator] invalid globalMissingFallback '{}' (not a current block); "
                        + "using REPORT", Config.GLOBAL_MISSING_FALLBACK.get());
                globalPolicy = EncounterPolicy.REPORT;
            } else {
                globalFallbackTag = BlockStateTag.ofId(rl.toString());
            }
        }

        CompileResult result = MigrationPackCompiler.compile(
                packs, activeMods, Config.MAX_CHUNK_SAMPLES.get(), globalPolicy, globalFallbackTag);

        lastErrors = List.copyOf(result.errors());
        lastWarnings = List.copyOf(result.warnings());
        for (String w : result.warnings()) {
            LOGGER.warn("[BlockMigrator] {}", w);
        }
        for (String e : result.errors()) {
            LOGGER.error("[BlockMigrator] {}", e);
        }

        // Keep-old-on-failure: once a set is live, a reload with validation errors (e.g. a typo in
        // one pack) must not drop that pack's rules and let its ids decode to air.
        if (!result.errors().isEmpty() && published.get() != null) {
            LOGGER.error("[BlockMigrator] reload rejected with {} error(s); keeping the previously published set ({})",
                    result.errors().size(), origin);
            return false;
        }
        if (!result.anyPackUsable()) {
            // No pack contributed a rule/legacy id, but the published set still carries the
            // modern-registry snapshot: GLOBAL_MISSING detection (any namespace) keeps working
            // even when no migration packs are active at all.
            LOGGER.warn(
                    "[BlockMigrator] no usable migration rules ({}); publishing detection-only set ({}). "
                            + "Built-in compatibility migrations and globally missing block detection remain available.",
                    result.errors().isEmpty() ? "no packs found" : result.errors().size() + " validation error(s)", origin);
            published.set(result.set());
            return true;
        }
        if (!result.errors().isEmpty()) {
            LOGGER.error(
                    "[BlockMigrator] compiled with {} error(s) in rejected pack(s); valid packs are still active ({}).",
                    result.errors().size(), origin);
        }

        published.set(result.set());
        LOGGER.info(
                "[BlockMigrator] published migration set ({}): {} packs, {} automatic rule(s), {} held-back legacy id(s), "
                        + "{} modern block id(s) in registry snapshot (global missing detection {})",
                origin,
                result.packs().size(),
                result.set().totalAutomaticRules(),
                result.set().legacyIdCount(),
                result.set().modernBlockIdCount(),
                result.set().globalMissingDetectionEnabled() ? "active" : "DISABLED");
        return true;
    }

    // ------------------------------------------------------------------
    // the hot path (called from the ChunkSerializer mixin, on chunk-load threads)
    // ------------------------------------------------------------------

    /**
     * Migrates one chunk's NBT in place, if a migration set is published and migration is
     * enabled. Aborted or failed conversions stop decoding: permitting unknown IDs to reach
     * vanilla's fallback could save missing blocks or inventories into the destination world.
     */
    public boolean onChunkNbtRead(ServerLevel level, ChunkPos pos, CompoundTag tag) {
        CompiledMigrationSet set = published.get();
        if (set == null) {
            return false; // no migrations published: one volatile read, done
        }
        boolean changed=false;
        try {
            String dimensionId = level.dimension().location().toString();
            var outcome = ChunkMigration.migrateChunk(
                    dimensionId,
                    pos.x,
                    pos.z,
                    tag,
                    set,
                    set.statistics(),
                    set.statistics().encounters(),
                    set.fallbackTag(),
                    Config.VERBOSE_CHUNK_LOGGING.get());
            changed=outcome.changed() && !outcome.aborted();
            com.ashley.blockmigrator.migration.MissingBlockLog.record(
                    level.getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT),
                    dimensionId, pos.x, pos.z, tag, set, outcome.errors());
            if (!outcome.errors().isEmpty()) {
                LOGGER.warn("[BlockMigrator] chunk {},{}: {} migration issue(s): {}", pos.x, pos.z,
                        outcome.errors().size(), outcome.errors().stream().limit(5).toList());
            }
            com.ashley.blockmigrator.migration.MigrationLoadException.requireComplete(outcome,dimensionId,pos.x,pos.z);
        } catch (com.ashley.blockmigrator.migration.MigrationLoadException blocked) {
            throw blocked;
        } catch (Exception e) {
            set.statistics().error();
            LOGGER.error("[BlockMigrator] unexpected error migrating chunk {},{} — decoding blocked", pos.x, pos.z, e);
            throw new com.ashley.blockmigrator.migration.MigrationLoadException("Migration failed before decoding chunk "+pos.x+","+pos.z,e);
        }
        return changed;
    }

    // ------------------------------------------------------------------
    // command/report accessors
    // ------------------------------------------------------------------

    public List<String> lastErrors() {
        return lastErrors;
    }

    public List<String> lastWarnings() {
        return lastWarnings;
    }

    public List<ParseError> lastParseErrors() {
        return lastParseErrors;
    }

    /** Renders the JSON migration report (stats + encounters). Thread-safe; called on stop/reload. */
    public String renderReport() {
        CompiledMigrationSet set = published.get();
        if (set == null) {
            return "{}";
        }
        List<java.util.Map<String, Object>> packs = new ArrayList<>();
        for (CompiledMigrationSet.CompiledPackInfo p : set.packs()) {
            java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("id", p.id());
            m.put("version", p.version());
            m.put("description", p.description());
            m.put("source", p.source());
            m.put("active", p.active());
            if (p.inactiveReason() != null) {
                m.put("inactive_reason", p.inactiveReason());
            }
            m.put("required_mods", p.requiredMods());
            m.put("automatic_rules", p.automaticRules());
            if (!p.heldBackCounts().isEmpty()) {
                m.put("held_back", p.heldBackCounts());
            }
            packs.add(m);
        }
        return set.statistics().encounters().renderReport(
                set.statistics(),
                minecraftVersion(),
                neoForgeVersion(),
                packs);
    }

    private static String minecraftVersion() {
        try {
            return net.minecraft.SharedConstants.getCurrentVersion().getName();
        } catch (Throwable t) {
            return "1.21.1";
        }
    }

    private static String neoForgeVersion() {
        try {
            return ModList.get().getModContainerById("neoforge")
                    .map(c -> c.getModInfo().getVersion().toString())
                    .orElse("unknown");
        } catch (Throwable t) {
            return "unknown";
        }
    }
}
