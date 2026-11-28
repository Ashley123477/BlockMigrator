package com.ashley.blockmigrator.migration.palette;

import com.ashley.blockmigrator.BlockMigrator;
import com.ashley.blockmigrator.migration.EncounterPolicy;
import com.ashley.blockmigrator.migration.EncounterReporter;
import com.ashley.blockmigrator.migration.MigrationAction;
import com.ashley.blockmigrator.migration.MigrationClass;
import com.ashley.blockmigrator.migration.MigrationStatistics;
import com.ashley.blockmigrator.migration.compile.CompiledMigrationRule;
import com.ashley.blockmigrator.migration.compile.CompiledMigrationSet;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import com.ashley.blockmigrator.migration.compat.NiftyPostMigration;
import com.ashley.blockmigrator.migration.compat.GarageDoorStateMigration;
import com.ashley.blockmigrator.migration.compat.SupplementariesSignMigration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.slf4j.Logger;

/**
 * Migrates one serialized chunk's section palettes in place, before vanilla decodes any
 * block state. This is the hot path: it must be cheap for chunks that contain no legacy ids and
 * must never touch the world (no levels, no chunk loading, no registry mutation) — it works only
 * on the supplied NBT and the immutable compiled rule set.
 *
 * <p>Per-section algorithm (see {@link PaletteRepacker} for the storage format):
 *
 * <ol>
 *   <li>pass 1 (scan): parse each palette entry, look up its rule (O(1) hash), decide the
 *       per-entry action, collect encounters;
 *   <li>if any entry demands {@link EncounterPolicy#ABORT_CHUNK} the whole chunk is left
 *       untouched;
 *   <li>pass 2 (write): transform entries, canonicalise; if the transformed palette is
 *       duplicate-free the <em>fast path</em> rewrites only the palette entry tags and leaves the
 *       packed {@code data} longs untouched; otherwise the <em>repack path</em> rewrites palette
 *       and packed data together.
 * </ol>
 *
 * <p>Per-entry decision order: (1) an automatic/held-back <em>rule</em> (migration packs win),
 * (2) a <em>held-back legacy entry</em> (reported under its pack class), (3) GLOBAL_MISSING —
 * the id is claimed by neither of the above and is absent from the compiled snapshot of the
 * <strong>entire</strong> current block registry (all namespaces); 1.21.1 would decode it to
 * air, so it is reported with the policy carried by the compiled set (default REPORT). The
 * modern-snapshot check is one in-memory {@code HashSet.contains} — no registry, IO, or world
 * access on this thread.
 *
 * <p>Transaction safety: each section's replacement {@code block_states} compound is fully built
 * in locals before being written with a single {@code put}; on any failure the original section
 * NBT is preserved and the error is recorded.
 */
public final class PaletteMigrator {
    private static final Logger LOGGER = BlockMigrator.LOGGER;

    private PaletteMigrator() {}

    /** Result of migrating one chunk. */
    public record ChunkOutcome(
            boolean changed,
            boolean aborted,
            int sectionsInspected,
            int sectionsChanged,
            int fastPathSections,
            int repackedSections,
            int malformedSections,
            long entriesTransformed,
            long positionsTransformed,
            List<String> errors) {}

    /**
     * Migrates the chunk NBT in place.
     *
     * @param dimensionId dimension id string for reports (may be null)
     * @param chunkX chunk x (for reports)
     * @param chunkZ chunk z (for reports)
     * @param chunkTag the chunk compound as read from disk (mutated in place on success)
     * @param set the currently published migration set
     * @param stats aggregate statistics (thread-safe)
     * @param encounters per-id encounter reporter (thread-safe)
     * @param fallbackTag precomputed fallback block state tag, or null when none configured
     * @return the outcome (never throws; failures are recorded in {@code errors})
     */
    public static ChunkOutcome migrateChunk(
            String dimensionId,
            int chunkX,
            int chunkZ,
            CompoundTag chunkTag,
            CompiledMigrationSet set,
            MigrationStatistics stats,
            EncounterReporter encounters,
            BlockStateTag fallbackTag,
            boolean verboseLogging) {
        stats.chunkInspected();
        List<String> errors = new ArrayList<>();
        if (!chunkTag.contains("sections", Tag.TAG_LIST)) {
            return new ChunkOutcome(false, false, 0, 0, 0, 0, 0, 0, 0, errors);
        }
        ListTag sections = chunkTag.getList("sections", Tag.TAG_COMPOUND);
        int nSections = sections.size();
        if (nSections == 0) {
            return new ChunkOutcome(false, false, 0, 0, 0, 0, 0, 0, 0, errors);
        }

        // ---- pass 1: scan all sections, decide per-entry actions, collect encounters ----
        // Per-chunk local state (single thread per chunk load).
        @SuppressWarnings("unchecked")
        BlockStateTag[][] transformed = new BlockStateTag[nSections][];
        @SuppressWarnings("unchecked")
        BlockStateTag[][] originalTags = new BlockStateTag[nSections][];
        CompoundTag[] bsCompounds = new CompoundTag[nSections];
        CompoundTag[] sectionCompounds = new CompoundTag[nSections];
        boolean[] sectionHasWork = new boolean[nSections];
        boolean abortChunk = false;
        // per-chunk encounter accumulation for held-back/unrecognized ids (sampled chunk lists)
        Map<String, EncounterAccumulator> encounterAcc = new HashMap<>();
        long entriesTransformed = 0;

        for (int s = 0; s < nSections; s++) {
            if (!(sections.get(s) instanceof CompoundTag section)) {
                continue;
            }
            stats.sectionInspected();
            sectionCompounds[s] = section;
            if (!section.contains("block_states", Tag.TAG_COMPOUND)) {
                continue;
            }
            CompoundTag bs = section.getCompound("block_states");
            if (!bs.contains("palette", Tag.TAG_LIST)) {
                continue;
            }
            ListTag palette = bs.getList("palette", Tag.TAG_COMPOUND);
            int n = palette.size();
            if (n < 1) {
                continue;
            }
            bsCompounds[s] = bs;
            BlockStateTag[] tags = new BlockStateTag[n];
            BlockStateTag[] newTags = new BlockStateTag[n];
            boolean sectionWork = false;
            // Per-section lazy position counts (index -> how many of the 4,096 positions
            // reference it), computed only when this section contains a GLOBAL_MISSING entry.
            int[] globalMissingCounts = null;
            for (int i = 0; i < n; i++) {
                Tag entryTag = palette.get(i);
                if (!(entryTag instanceof CompoundTag entry)) {
                    continue; // malformed entry: vanilla will handle (air) — leave as-is
                }
                String name = entry.getString("Name");
                if (name.isEmpty()) {
                    continue;
                }
                stats.paletteEntryInspected();
                BlockStateTag tag = BlockStateTag.fromNbt(entry);
                tags[i] = tag;

                CompiledMigrationRule rule = set.match(name, tag);
                if (rule != null) {
                    stats.encounter(rule.classification());
                    if (rule.action() == MigrationAction.MIGRATE) {
                        BlockStateTag t = rule.transform().apply(tag, rule.target(), null);
                        t = com.ashley.blockmigrator.migration.compat.CreateDecoMigration.orientPlacard(tag, t);
                        newTags[i] = t;
                        if (!t.equals(tag)) {
                            sectionWork = true;
                        }
                        entriesTransformed++;
                        encounters.record(name, rule.classification(), "migrated", rule.packId(), rule.metadata(), 1, null, true);
                    } else {
                        EncounterPolicy policy = rule.policy();
                        if (policy == EncounterPolicy.ABORT_CHUNK) {
                            abortChunk = true;
                        } else if (policy == EncounterPolicy.REPLACE_WITH_FALLBACK && fallbackTag != null) {
                            newTags[i] = fallbackTag;
                            sectionWork = true;
                            entriesTransformed++;
                        } // REPORT: leave the entry untouched
                        accumulateEncounter(encounterAcc, name, rule.classification(), policy.name(), rule.packId(), rule.metadata(), section);
                    }
                } else if (set.legacyEntry(name) != null) {
                    CompiledMigrationSet.LegacyEntry le = set.legacyEntry(name);
                    stats.encounter(le.classification());
                    accumulateEncounter(encounterAcc, name, le.classification(), le.policy().name(), le.packId(), le.metadata(), section);
                } else if (SupplementariesSignMigration.isLegacyId(name)
                        && !SupplementariesSignMigration.migrate(tag).equals(tag)
                        && set.isModern(SupplementariesSignMigration.migrate(tag).id())) {
                    newTags[i] = SupplementariesSignMigration.migrate(tag);
                    sectionWork = true;
                    entriesTransformed++;
                    encounters.record(name, MigrationClass.SAFE_AUTO_VISUAL_CHANGE, "migrated",
                            "builtin_supplementaries_signs", Map.of("target", newTags[i].id()), 1, null, true);
                } else if (set.isModern(name)) {
                    BlockStateTag post = com.ashley.blockmigrator.migration.compat.BananaFrondStateMigration.migrate(
                            GarageDoorStateMigration.migrate(NiftyPostMigration.migrate(tag)));
                    if (!post.equals(tag)) {
                        newTags[i] = post;
                        sectionWork = true;
                        entriesTransformed++;
                    }
                } else if (set.globalMissingDetectionEnabled()) {
                    // GLOBAL_MISSING: the id is claimed by no migration rule and no held-back
                    // entry in ANY namespace, and the compile-time snapshot of the entire
                    // current registry does not contain it. In 1.21.1 the block-state codec
                    // decodes it to air, so this is reported explicitly (not as an ordinary
                    // "unrecognized value"). Detection is a single in-memory contains check —
                    // no registry, IO, or world access on the chunk thread.
                    EncounterPolicy policy = set.globalMissingPolicy();
                    if (policy == EncounterPolicy.ABORT_CHUNK) {
                        abortChunk = true;
                    } else if (policy == EncounterPolicy.REPLACE_WITH_FALLBACK) {
                        BlockStateTag fb = set.globalMissingFallbackTag();
                        if (fb != null) {
                            newTags[i] = fb;
                            sectionWork = true;
                            entriesTransformed++;
                        }
                    }
                    if (globalMissingCounts == null) {
                        globalMissingCounts = positionCountsPerIndex(sectionData(bs, n), n);
                    }
                    int positions = (globalMissingCounts == null) ? 1 : globalMissingCounts[i];
                    stats.globalMissingOccurrence(positions);
                    accumulateEncounter(
                            encounterAcc, name, MigrationClass.GLOBAL_MISSING, policy.name(),
                            null, Map.of("currently_registered", false), section, positions);
                }
            }
            // finalize per-entry decisions
            for (int i = 0; i < n; i++) {
                if (tags[i] != null) {
                    newTags[i] = newTags[i] == null ? tags[i] : newTags[i];
                }
            }
            if (sectionWork) {
                transformed[s] = newTags;
                originalTags[s] = tags;
            }
            sectionHasWork[s] = sectionWork;
        }

        if (abortChunk) {
            stats.chunkAborted();
            LOGGER.warn(
                    "[BlockMigrator] Chunk {}:{} in {} aborted: an id with ABORT_CHUNK policy was encountered; chunk left untouched",
                    chunkX, chunkZ, dimensionId);
            return new ChunkOutcome(false, true, nSections, 0, 0, 0, 0, 0, 0, errors);
        }

        // Publish the accumulated encounters (held-back / unrecognized) with their chunk
        // samples. This must happen even when no section required migration work: a chunk can
        // contain only report-only ids and still be an important encounter record.
        for (Map.Entry<String, EncounterAccumulator> e : encounterAcc.entrySet()) {
            EncounterAccumulator acc = e.getValue();
            encounters.record(
                    e.getKey(),
                    acc.cls,
                    acc.policy,
                    acc.packId,
                    acc.metadata,
                    acc.count,
                    new EncounterReporter.ChunkSample(dimensionId, chunkX, chunkZ, List.copyOf(acc.sections), acc.count),
                    false);
        }

        if (!anyWork(sectionHasWork)) {
            return new ChunkOutcome(false, false, nSections, 0, 0, 0, 0, 0, 0, errors);
        }

        // ---- pass 2: write changes (per-section transactional) ----
        int sectionsChanged = 0;
        int fastPath = 0;
        int repacked = 0;
        int malformed = 0;
        long positionsTransformed = 0;

        for (int s = 0; s < nSections; s++) {
            if (!sectionHasWork[s]) {
                continue;
            }
            CompoundTag section = sectionCompounds[s];
            CompoundTag bs = bsCompounds[s];
            ListTag palette = bs.getList("palette", Tag.TAG_COMPOUND);
            int n = palette.size();
            BlockStateTag[] newTags = transformed[s];
            try {
                // read + validate old data (throws RepackException on malformed input)
                long[] oldData = PaletteRepacker.readData(bs.get("data"), n);
                List<BlockStateTag> newPaletteTags = new ArrayList<>(n);
                for (int i = 0; i < n; i++) {
                    newPaletteTags.add(newTags[i]);
                }
                // Malformed (non-compound) entries keep their original tag object; canonical
                // handling only covers well-formed entries, so nulls must be preserved 1:1.
                List<BlockStateTag> wellFormed = new ArrayList<>(n);
                List<Integer> wellFormedIndices = new ArrayList<>(n);
                for (int i = 0; i < n; i++) {
                    if (originalTags[s][i] != null) {
                        wellFormed.add(newTags[i]);
                        wellFormedIndices.add(i);
                    }
                }
                PaletteRepacker.CanonicalResult canonical = PaletteRepacker.canonicalize(wellFormed);
                CompoundTag newBs = new CompoundTag();
                if (PaletteRepacker.fastPathPossible(canonical)) {
                    // Fast path: rewrite only the palette entry tags; packed data is untouched
                    // (same size, same width, identity index remap).
                    ListTag newPalette = new ListTag();
                    for (int i = 0; i < n; i++) {
                        if (originalTags[s][i] != null) {
                            newPalette.add(newTags[i].toNbt());
                        } else {
                            newPalette.add(palette.get(i));
                        }
                    }
                    newBs.put("palette", newPalette);
                    if (oldData != null) {
                        newBs.putLongArray("data", oldData);
                    }
                    fastPath++;
                } else {
                    // Repack path: duplicate collapse / width change — rewrite palette AND data.
                    // NOTE: malformed entries break the index alignment between old and new
                    // palettes; in that (corrupt-chunk) case we fall back to keeping the original
                    // section untouched.
                    if (wellFormedIndices.size() != n) {
                        malformed++;
                        stats.error();
                        errors.add("section in chunk " + chunkX + "," + chunkZ + " (Y=" + section.getByte("Y")
                                + ") has malformed palette entries; section left untouched");
                        continue;
                    }
                    long[] newData = PaletteRepacker.repack(readOldPalette(palette), oldData, canonical);
                    ListTag newPalette = new ListTag();
                    for (BlockStateTag t : canonical.newPalette()) {
                        newPalette.add(t.toNbt());
                    }
                    newBs.put("palette", newPalette);
                    if (newData != null) {
                        newBs.putLongArray("data", newData);
                    }
                    repacked++;
                }
                // Exact count of the 4,096 positions whose entry changed (one pass per changed
                // section).
                long sectionPositions = countChangedPositions(oldData, n, originalTags[s], newTags);
                positionsTransformed += sectionPositions;
                // Single atomic write point for this section.
                section.put("block_states", newBs);
                stats.sectionChanged();
                sectionsChanged++;
                if (verboseLogging) {
                    int changedEntries = 0;
                    for (int i = 0; i < n; i++) {
                        if (!java.util.Objects.equals(newTags[i], originalTags[s][i])) {
                            changedEntries++;
                        }
                    }
                    LOGGER.debug(
                            "[BlockMigrator] Chunk {},{} section {}: {} of {} palette entries migrated, {} block positions affected",
                            chunkX, chunkZ, section.getByte("Y"), changedEntries, n, sectionPositions);
                }
            } catch (RuntimeException e) {
                // Preserve the original section; record the error.
                malformed++;
                stats.error();
                String msg = "section migration failed in chunk " + chunkX + "," + chunkZ + " (dim " + dimensionId
                        + ", Y=" + section.getByte("Y") + "): " + e;
                errors.add(msg);
                LOGGER.error("[BlockMigrator] {}", msg);
            }
        }

        stats.sectionsFastPath(fastPath);
        stats.sectionsRepacked(repacked);
        stats.addPaletteEntriesTransformed(entriesTransformed);
        stats.blockPositionsTransformed(positionsTransformed);
        boolean changed = sectionsChanged > 0;
        if (changed) {
            stats.chunkChanged();
        }
        // (encounter publication happened earlier, before the no-work early return)
        return new ChunkOutcome(
                changed, abortChunk, nSections, sectionsChanged, fastPath, repacked, malformed, entriesTransformed, positionsTransformed, errors);
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private static final class EncounterAccumulator {
        final MigrationClass cls;
        final String policy;
        final String packId;
        final Map<String, Object> metadata;
        int count = 0;
        final java.util.Set<Integer> sections = new java.util.LinkedHashSet<>();

        EncounterAccumulator(MigrationClass cls, String policy, String packId, Map<String, Object> metadata) {
            this.cls = cls;
            this.policy = policy;
            this.packId = packId;
            this.metadata = metadata;
        }
    }

    private static void accumulateEncounter(
            Map<String, EncounterAccumulator> acc,
            String id,
            MigrationClass cls,
            String policy,
            String packId,
            Map<String, Object> metadata,
            CompoundTag section) {
        accumulateEncounter(acc, id, cls, policy, packId, metadata, section, 1);
    }

    /**
     * Same, with an explicit occurrence count (GLOBAL_MISSING accumulates block positions,
     * not one per palette entry).
     */
    private static void accumulateEncounter(
            Map<String, EncounterAccumulator> acc,
            String id,
            MigrationClass cls,
            String policy,
            String packId,
            Map<String, Object> metadata,
            CompoundTag section,
            int count) {
        int y = section.getByte("Y");
        EncounterAccumulator a = acc.computeIfAbsent(id, k -> new EncounterAccumulator(cls, policy, packId, metadata));
        a.count += count;
        if (a.sections.size() < EncounterReporter.MAX_SECTIONS_PER_CHUNK_SAMPLE) {
            a.sections.add(y);
        }
    }

    private static boolean anyWork(boolean[] work) {
        for (boolean b : work) {
            if (b) {
                return true;
            }
        }
        return false;
    }

    private static List<BlockStateTag> readOldPalette(ListTag palette) {
        List<BlockStateTag> out = new ArrayList<>(palette.size());
        for (int i = 0; i < palette.size(); i++) {
            out.add(palette.get(i) instanceof CompoundTag c ? BlockStateTag.fromNbt(c) : BlockStateTag.ofId(""));
        }
        return out;
    }

    /**
     * The section's packed {@code data} longs, or null when absent/unreadable (malformed
     * section — callers fall back to per-entry counting instead of per-position).
     */
    private static long[] sectionData(CompoundTag bs, int n) {
        if (n == 1) {
            return null; // single-entry sections serialize no data field
        }
        try {
            return PaletteRepacker.readData(bs.get("data"), n);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * Exact per-palette-index position counts over the section's 4,096 positions: element
     * {@code i} holds how many positions reference palette index {@code i}. Returns null when
     * the packed data is absent/malformed (callers fall back to per-entry counting). Shared
     * with the changed-position statistics so both use one counting implementation.
     */
    private static int[] positionCountsPerIndex(long[] oldData, int n) {
        int[] oldValues;
        if (n == 1) {
            oldValues = new int[4096]; // all zero
        } else if (oldData == null) {
            return null;
        } else {
            oldValues = PaletteRepacker.unpack(oldData, PaletteRepacker.widthFor(n));
        }
        int[] counts = new int[n];
        for (int k = 0; k < 4096; k++) {
            counts[oldValues[k]]++;
        }
        return counts;
    }

    /**
     * Exact count of the 4,096 positions whose palette entry changed (for statistics). Uses the
     * old packed data when present; a single-entry old palette means all 4,096 positions are
     * entry 0. (In the write path the data is always readable, so the shared counter never
     * returns null here.)
     */
    private static long countChangedPositions(long[] oldData, int n, BlockStateTag[] oldTags, BlockStateTag[] newTags) {
        int[] counts = positionCountsPerIndex(oldData, n);
        long changed = 0;
        for (int i = 0; i < n; i++) {
            if (oldTags[i] != null && !newTags[i].equals(oldTags[i])) {
                changed += counts[i];
            }
        }
        return changed;
    }

}
