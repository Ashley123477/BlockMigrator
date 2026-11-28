package com.ashley.blockmigrator.migration.compile;

import com.ashley.blockmigrator.migration.EncounterPolicy;
import com.ashley.blockmigrator.migration.MigrationClass;
import com.ashley.blockmigrator.migration.MigrationStatistics;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import java.util.Map;
import java.util.Set;


/**
 * The immutable, atomically published runtime migration set. Built by the compiler and published
 * via an {@link java.util.concurrent.atomic.AtomicReference}; the chunk-loading hot path only ever
 * reads this object (and the thread-safe statistics it carries), never mutable pack state.
 *
 * <p>Lookups:
 *
 * <ul>
 *   <li>{@link #match(String, BlockStateTag)} — O(1) hash lookup for ordinary id renames; a
 *       conditional rule (if any) is then tested with exact property matches.
 *   <li>{@link #legacyEntry(String)} — report-only legacy ids (held-back classes).
 *   <li>{@link #watchesNamespace(String)} — cheap prefilter for namespaces a pack watches.
 *   <li>{@link #isModern(String)} — O(1) membership check in the compile-time snapshot of the
 *       <em>entire</em> current block registry (all namespaces); together with the rule/legacy
 *       lookups above this drives GLOBAL_MISSING detection without any registry access.
 * </ul>
 */
public final class CompiledMigrationSet {
    private final com.ashley.blockmigrator.migration.compat.CompatibilitySnapshot compatibility;

    public com.ashley.blockmigrator.migration.compat.CompatibilitySnapshot compatibility() {
        return compatibility;
    }
    /** Rules for one source id: an unconditional rule and/or conditional rules. */
    public record RuleEntry(CompiledMigrationRule direct, CompiledMigrationRule[] conditional) {
        public static RuleEntry direct(CompiledMigrationRule rule) {
            return new RuleEntry(rule, null);
        }

        public static RuleEntry conditional(CompiledMigrationRule... rules) {
            return new RuleEntry(null, rules);
        }

        public static RuleEntry of(CompiledMigrationRule direct, CompiledMigrationRule[] conditional) {
            return new RuleEntry(direct, conditional);
        }
    }

    /** A report-only legacy id (no automatic migration). */
    public record LegacyEntry(
            MigrationClass classification, EncounterPolicy policy, String packId, Map<String, Object> metadata) {}

    private final Map<String, RuleEntry> bySourceId;
    private final Map<String, LegacyEntry> legacyIds;
    private final Set<String> watchedNamespaces;
    /**
     * Compile-time snapshot of <strong>every</strong> modern block id in the current registry,
     * <strong>all namespaces</strong> (minecraft + every loaded mod). Lets the hot path decide,
     * with a single in-memory {@code contains} check, whether a serialized id still exists in
     * the current 1.21.1 registry — no registry access at chunk-load time. An id that no rule
     * or legacy entry claims and that is absent from this snapshot is {@code GLOBAL_MISSING}.
     */
    private final Set<String> modernBlockIds;
    private final java.util.List<CompiledPackInfo> packs;
    private final MigrationStatistics statistics;
    private final String fallbackBlockId; // may be null
    private final BlockStateTag fallbackTag; // may be null; precomputed for the hot path
    /** True when the registry snapshot is non-empty and GLOBAL_MISSING detection is active. */
    private final boolean globalMissingDetectionEnabled;
    /** Policy applied to GLOBAL_MISSING ids (config-driven; REPORT is the safe default). */
    private final EncounterPolicy globalMissingPolicy;
    /** Precomputed fallback state for REPLACE_WITH_FALLBACK, or null (validated at compile time). */
    private final BlockStateTag globalMissingFallbackTag;
    private final long compiledAtMillis;
    private final int totalAutomaticRules;

    CompiledMigrationSet(
            Map<String, RuleEntry> bySourceId,
            Map<String, LegacyEntry> legacyIds,
            Set<String> watchedNamespaces,
            Set<String> modernBlockIds,
            java.util.List<CompiledPackInfo> packs,
            MigrationStatistics statistics,
            String fallbackBlockId,
            BlockStateTag fallbackTag,
            boolean globalMissingDetectionEnabled,
            EncounterPolicy globalMissingPolicy,
            BlockStateTag globalMissingFallbackTag,
            int totalAutomaticRules) {
        this.bySourceId = Map.copyOf(bySourceId);
        this.compatibility = com.ashley.blockmigrator.migration.compat.CompatibilitySnapshot.capture();
        this.legacyIds = Map.copyOf(legacyIds);
        this.watchedNamespaces = Set.copyOf(watchedNamespaces);
        this.modernBlockIds = Set.copyOf(modernBlockIds);
        this.packs = java.util.List.copyOf(packs);
        this.statistics = statistics;
        this.fallbackBlockId = fallbackBlockId;
        this.fallbackTag = fallbackTag;
        this.globalMissingDetectionEnabled = globalMissingDetectionEnabled;
        this.globalMissingPolicy = globalMissingPolicy;
        this.globalMissingFallbackTag = globalMissingFallbackTag;
        this.compiledAtMillis = System.currentTimeMillis();
        this.totalAutomaticRules = totalAutomaticRules;
    }

    public static CompiledMigrationSet empty(MigrationStatistics statistics) {
        return new CompiledMigrationSet(
                Map.of(), Map.of(), Set.of(), Set.of(), java.util.List.of(),
                statistics, null, null, false, EncounterPolicy.REPORT, null, 0);
    }

    /** Metadata about one compiled pack, for /list and reports. */
    public record CompiledPackInfo(
            String id,
            int version,
            String description,
            String source,
            boolean active,
            String inactiveReason,
            java.util.List<String> requiredMods,
            int automaticRules,
            Map<MigrationClass, Integer> heldBackCounts) {}

    public java.util.List<CompiledPackInfo> packs() {
        return packs;
    }

    /** O(1) rule lookup; returns null when no rule matches. */
    public CompiledMigrationRule match(String id, BlockStateTag tag) {
        RuleEntry entry = bySourceId.get(id);
        if (entry == null) {
            return null;
        }
        if (entry.direct() != null) {
            return entry.direct();
        }
        if (entry.conditional() != null) {
            for (CompiledMigrationRule rule : entry.conditional()) {
                if (rule.condition().matches(tag)) {
                    return rule;
                }
            }
        }
        return null;
    }

    /** Report-only entry for a legacy id, or null. */
    public LegacyEntry legacyEntry(String id) {
        return legacyIds.get(id);
    }

    /** Cheap namespace prefilter: true when at least one rule/legacy id uses this namespace. */
    public boolean watchesNamespace(String namespace) {
        return watchedNamespaces.contains(namespace);
    }

    /**
     * Whether the id is a modern (registry-known) block, per the compile-time snapshot of the
     * <strong>entire</strong> current block registry (all namespaces). O(1) in-memory lookup;
     * no registry access at call time.
     */
    public boolean isModern(String id) {
        return modernBlockIds.contains(id);
    }

    /** Number of block ids in the modern registry snapshot (0 when detection is disabled). */
    public int modernBlockIdCount() {
        return modernBlockIds.size();
    }

    /** True when GLOBAL_MISSING detection is active (registry snapshot was non-empty at compile time). */
    public boolean globalMissingDetectionEnabled() {
        return globalMissingDetectionEnabled;
    }

    /** Policy applied to GLOBAL_MISSING ids (always non-null). */
    public EncounterPolicy globalMissingPolicy() {
        return globalMissingPolicy;
    }

    /** Precomputed fallback state for GLOBAL_MISSING REPLACE_WITH_FALLBACK, or null. */
    public BlockStateTag globalMissingFallbackTag() {
        return globalMissingFallbackTag;
    }

    public MigrationStatistics statistics() {
        return statistics;
    }

    public String fallbackBlockId() {
        return fallbackBlockId;
    }

    /** Precomputed fallback state (serialized form of the block's default state), or null. */
    public BlockStateTag fallbackTag() {
        return fallbackTag;
    }

    public long compiledAtMillis() {
        return compiledAtMillis;
    }

    public int totalAutomaticRules() {
        return totalAutomaticRules;
    }

    public int legacyIdCount() {
        return legacyIds.size();
    }

    public int ruleCount() {
        return bySourceId.size();
    }

    public boolean isEmpty() {
        return bySourceId.isEmpty() && legacyIds.isEmpty();
    }

    /** The set of all source ids (for validation reports). */
    public Set<String> sourceIds() {
        return bySourceId.keySet();
    }
}
