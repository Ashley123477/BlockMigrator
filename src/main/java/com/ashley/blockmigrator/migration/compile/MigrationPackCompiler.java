package com.ashley.blockmigrator.migration.compile;

import com.ashley.blockmigrator.migration.EncounterPolicy;
import com.ashley.blockmigrator.migration.EncounterReporter;
import com.ashley.blockmigrator.migration.MigrationAction;
import com.ashley.blockmigrator.migration.MigrationClass;
import com.ashley.blockmigrator.migration.MigrationStatistics;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema.LoadedPack;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema.RawLegacyId;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema.RawPack;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema.RawRule;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

/**
 * Compiles validated raw packs into the immutable {@link CompiledMigrationSet} that is published
 * atomically to the chunk-loading hot path. Compilation is expensive (registry lookups, property
 * metadata) and happens only at startup and on /reload — never on the load path.
 *
 * <p>Packs whose {@code required_mods} are not all loaded are compiled as <em>inactive</em>:
 * they contribute no rules and are never migrated (their legacy ids are left untouched), which
 * is the safe behavior when the owning mod is absent.
 */
public final class MigrationPackCompiler {
    private MigrationPackCompiler() {}

    /**
     * The result of a full compile plus diagnostics. {@code set} is never null: it always
     * carries the modern-registry snapshot (so GLOBAL_MISSING detection works even when no
     * pack contributes a rule); {@code anyPackUsable} is true only when at least one pack
     * contributed a rule or a held-back legacy id.
     */
    public record CompileResult(
            CompiledMigrationSet set,
            List<String> errors,
            List<String> warnings,
            List<CompiledMigrationSet.CompiledPackInfo> packs,
            boolean anyPackUsable) {}

    /** Compile with the default GLOBAL_MISSING policy (REPORT, no fallback replacement). */
    public static CompileResult compile(List<LoadedPack> packs, Set<String> activeMods, int maxChunkSamples) {
        return compile(packs, activeMods, maxChunkSamples, EncounterPolicy.REPORT, null);
    }

    /**
     * Full compile.
     *
     * @param globalMissingPolicy policy for ids no pack knows and that are absent from the
     *     current registry snapshot (any namespace); validated against the enum, REPORT is the
     *     safe default
     * @param globalMissingFallbackTag precomputed fallback state for
     *     {@link EncounterPolicy#REPLACE_WITH_FALLBACK}, or null; validated by the caller
     *     (registry check) at compile time
     */
    public static CompileResult compile(
            List<LoadedPack> packs, Set<String> activeMods, int maxChunkSamples,
            EncounterPolicy globalMissingPolicy, BlockStateTag globalMissingFallbackTag) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        List<CompiledMigrationSet.CompiledPackInfo> packInfos = new ArrayList<>();

        // Compile-time snapshot of EVERY currently registered block id (all namespaces:
        // minecraft + every loaded mod). Built here — never on the chunk-load path — so the
        // hot path can classify globally missing ids with a single in-memory contains check.
        // An empty snapshot (registry not populated yet) disables GLOBAL_MISSING detection
        // for this set instead of flagging every id as missing.
        Set<String> modernBlockIds = new HashSet<>();
        for (var e : BuiltInRegistries.BLOCK.entrySet()) {
            modernBlockIds.add(e.getKey().location().toString());
        }
        boolean globalMissingDetectionEnabled = !modernBlockIds.isEmpty();

        Map<String, CompiledMigrationSet.RuleEntry> bySourceId = new HashMap<>();
        Map<String, CompiledMigrationSet.LegacyEntry> legacyIds = new HashMap<>();
        Set<String> namespaces = new HashSet<>();
        String fallbackBlockId = null;
        BlockStateTag fallbackTag = null;
        int automaticRules = 0;

        for (LoadedPack loaded : packs) {
            RawPack pack = loaded.pack();
            List<String> missingMods = new ArrayList<>();
            if (pack.requiredMods() != null) {
                for (String m : pack.requiredMods()) {
                    if (!activeMods.contains(m)) {
                        missingMods.add(m);
                    }
                }
            }
            if (!missingMods.isEmpty()) {
                String reason = "required mod(s) not loaded: " + String.join(", ", missingMods);
                packInfos.add(new CompiledMigrationSet.CompiledPackInfo(
                        pack.id(), pack.version(), pack.description(), loaded.source(),
                        false, reason, List.copyOf(pack.requiredMods()), 0, Map.of()));
                warnings.add("pack " + pack.id() + " inactive: " + reason);
                continue;
            }

            MigrationValidator.PackValidation v = MigrationValidator.validate(loaded, activeMods);
            if (!v.valid()) {
                for (String e : v.errors()) {
                    errors.add(e);
                }
                for (String w : v.warnings()) {
                    errors.add("(strict) " + w);
                }
                packInfos.add(new CompiledMigrationSet.CompiledPackInfo(
                        pack.id(), pack.version(), pack.description(), loaded.source(),
                        false, "rejected: " + v.errors().size() + " error(s)",
                        pack.requiredMods() == null ? List.of() : List.copyOf(pack.requiredMods()),
                        0, Map.of()));
                continue;
            }
            for (String w : v.warnings()) {
                warnings.add(w);
            }

            // ---- compile rules of this pack ----
            if (pack.rules() != null) {
                for (RawRule rule : pack.rules()) {
                    MigrationAction action = MigrationAction.parseLenient(rule.action());
                    MigrationClass cls = MigrationClass.parseLenient(rule.classification());
                    StateCondition cond = StateCondition.of(rule.when());
                    if (action == MigrationAction.MIGRATE) {
                        ResourceLocation toRl = ResourceLocation.tryParse(rule.to());
                        TargetStateMetadata target = TargetStateMetadata.of(toRl);
                        CompiledPropertyTransform transform =
                                CompiledPropertyTransform.compile(rule.properties(), target);
                        CompiledMigrationRule compiled = CompiledMigrationRule.of(
                                rule.from(), cond, action, cls, pack.id(), rule.index(),
                                rule.to(), target, transform, EncounterPolicy.REPORT, rule.metadata());
                        putRule(bySourceId, rule.from(), compiled);
                        automaticRules++;
                        addNamespace(namespaces, rule.from());
                    } else {
                        EncounterPolicy policy = resolvePolicy(pack, cls);
                        CompiledMigrationRule compiled = CompiledMigrationRule.of(
                                rule.from(), cond, action, cls, pack.id(), rule.index(),
                                null, null, null, policy, rule.metadata());
                        putRule(bySourceId, rule.from(), compiled);
                        addNamespace(namespaces, rule.from());
                    }
                }
            }

            // ---- legacy ids ----
            if (pack.legacyIds() != null) {
                for (RawLegacyId lid : pack.legacyIds()) {
                    MigrationClass cls = MigrationClass.parseLenient(lid.migrationClass());
                    EncounterPolicy policy = resolvePolicy(pack, cls);
                    Map<String, Object> metadata = lid.metadata();
                    if (!metadata.containsKey("currently_registered")) {
                        Map<String, Object> enriched = new java.util.LinkedHashMap<>(metadata);
                        // Compile-time fact (snapshot, not a registry lookup): whether this
                        // held-back id also exists in the current registry. Useful for
                        // distinguishing "known legacy id, gone" from "known legacy id,
                        // still registered".
                        enriched.put("currently_registered", modernBlockIds.contains(lid.id()));
                        metadata = enriched;
                    }
                    legacyIds.putIfAbsent(lid.id(), new CompiledMigrationSet.LegacyEntry(
                            cls, policy, pack.id(), metadata));
                    addNamespace(namespaces, lid.id());
                }
            }

            // ---- fallback block (first active pack wins) ----
            if (fallbackBlockId == null && pack.fallbackBlock() != null && !pack.fallbackBlock().isBlank()) {
                ResourceLocation rl = ResourceLocation.tryParse(pack.fallbackBlock());
                if (rl == null || BuiltInRegistries.BLOCK.getOptional(rl).isEmpty()) {
                    errors.add("pack " + pack.id() + ": fallback_block is not a modern block: " + pack.fallbackBlock());
                } else {
                    fallbackBlockId = pack.fallbackBlock();
                    fallbackTag = BlockStateTag.ofId(pack.fallbackBlock());
                }
            }

            packInfos.add(new CompiledMigrationSet.CompiledPackInfo(
                    pack.id(), pack.version(), pack.description(), loaded.source(),
                    true, null,
                    pack.requiredMods() == null ? List.of() : List.copyOf(pack.requiredMods()),
                    v.automaticRuleCount(), v.heldBackCounts()));
        }

        MigrationStatistics stats = new MigrationStatistics();
        EncounterReporter encounters = new EncounterReporter(maxChunkSamples);
        stats.bindEncounters(encounters);

        if (!globalMissingDetectionEnabled) {
            warnings.add("block registry snapshot is empty; GLOBAL_MISSING detection is disabled for this set"
                    + " (the registry is not populated yet at this compile point — it is republished"
                    + " before the first chunk load)");
        }

        CompiledMigrationSet set = new CompiledMigrationSet(
                bySourceId, legacyIds, namespaces, modernBlockIds, packInfos, stats,
                fallbackBlockId, fallbackTag,
                globalMissingDetectionEnabled, globalMissingPolicy, globalMissingFallbackTag,
                automaticRules);
        boolean usable = set.ruleCount() > 0 || set.legacyIdCount() > 0;
        return new CompileResult(set, errors, warnings, packInfos, usable);
    }

    private static EncounterPolicy resolvePolicy(RawPack pack, MigrationClass cls) {
        // Pack-level policy overrides per class; the safe default is REPORT (leave untouched,
        // record the encounter).
        Map<String, String> policies = pack.policies();
        if (policies != null) {
            String p = policies.get(cls.name());
            if (p == null) {
                p = policies.get("*");
            }
            if (p != null) {
                try {
                    return EncounterPolicy.valueOf(p.trim().toUpperCase(java.util.Locale.ROOT));
                } catch (IllegalArgumentException ignored) {
                    // invalid policy name: fall through to default
                }
            }
        }
        return EncounterPolicy.REPORT;
    }

    private static void putRule(Map<String, CompiledMigrationSet.RuleEntry> bySourceId, String id, CompiledMigrationRule rule) {
        bySourceId.compute(id, (k, existing) -> {
            if (existing == null) {
                return rule.isConditional() ? CompiledMigrationSet.RuleEntry.conditional(rule)
                        : CompiledMigrationSet.RuleEntry.direct(rule);
            }
            if (rule.isConditional()) {
                CompiledMigrationRule[] arr = existing.conditional() == null ? new CompiledMigrationRule[]{rule}
                        : merge(existing.conditional(), rule);
                // an unconditional rule (if any) stays authoritative alongside the conditionals
                return CompiledMigrationSet.RuleEntry.of(existing.direct(), arr);
            }
            if (existing.direct() != null) {
                // Two unconditional rules for the same id — the validator already rejected the
                // duplicate pair; keep the first.
                return existing;
            }
            // an unconditional rule supersedes a conditional-only entry (it wins at match time)
            return CompiledMigrationSet.RuleEntry.of(rule, existing.conditional());
        });
    }

    private static CompiledMigrationRule[] merge(CompiledMigrationRule[] existing, CompiledMigrationRule rule) {
        List<CompiledMigrationRule> list = new ArrayList<>(List.of(existing));
        list.add(rule);
        return list.toArray(new CompiledMigrationRule[0]);
    }

    private static void addNamespace(Set<String> namespaces, String id) {
        int slash = id.indexOf(':');
        namespaces.add(slash > 0 ? id.substring(0, slash) : "minecraft");
    }
}
