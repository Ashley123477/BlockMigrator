package com.ashley.blockmigrator.migration;

import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * Thread-safe aggregate migration statistics. Chunk deserialization runs on multiple IO threads,
 * so every counter is a {@link LongAdder}; incrementing a counter never takes a global lock.
 *
 * <p>Per-id encounter detail (which ids, in which chunks) is owned by {@link EncounterReporter};
 * this class holds only aggregate counters.
 */
public final class MigrationStatistics {
    private final LongAdder chunksInspected = new LongAdder();
    private final LongAdder chunksChanged = new LongAdder();
    private final LongAdder chunksAborted = new LongAdder();
    private final LongAdder sectionsInspected = new LongAdder();
    private final LongAdder sectionsChanged = new LongAdder();
    private final LongAdder sectionsFastPath = new LongAdder();
    private final LongAdder sectionsRepacked = new LongAdder();
    private final LongAdder paletteEntriesInspected = new LongAdder();
    private final LongAdder paletteEntriesTransformed = new LongAdder();
    private final LongAdder blockPositionsTransformed = new LongAdder();
    private final LongAdder propertiesDropped = new LongAdder();
    private final LongAdder unrecognizedIdEncounters = new LongAdder();
    private final LongAdder heldBackEncounters = new LongAdder();
    private final LongAdder globalMissingOccurrences = new LongAdder();
    private final LongAdder errors = new LongAdder();
    private final LongAdder framedMaterialsMigrated = new LongAdder();
    private final LongAdder framedMissingMaterialSlots = new LongAdder();
    private final LongAdder signsMigrated = new LongAdder();
    private final LongAdder blockEntityIdsMigrated = new LongAdder();

    public void signsMigrated(int count) { signsMigrated.add(count); }
    public long signsMigrated() { return signsMigrated.sum(); }
    public void blockEntityIdsMigrated(int count) { blockEntityIdsMigrated.add(count); }
    public long blockEntityIdsMigrated() { return blockEntityIdsMigrated.sum(); }

    public void framedMaterialsMigrated(int count) { framedMaterialsMigrated.add(count); }
    public long framedMaterialsMigrated() { return framedMaterialsMigrated.sum(); }
    public void framedMissingMaterialSlot() { framedMissingMaterialSlots.increment(); }
    public long framedMissingMaterialSlots() { return framedMissingMaterialSlots.sum(); }

    /** Total serialized-state occurrences encountered, per class (migrated + held-back). */
    private final ConcurrentHashMap<MigrationClass, LongAdder> classBlockCounts = new ConcurrentHashMap<>();

    /** Per-id encounter detail (bound once by the compiler). */
    private volatile EncounterReporter encounters;

    public void bindEncounters(EncounterReporter encounters) {
        this.encounters = encounters;
    }

    public EncounterReporter encounters() {
        return encounters;
    }

    public void chunkInspected() {
        chunksInspected.increment();
    }

    public void chunkChanged() {
        chunksChanged.increment();
    }

    public void chunkAborted() {
        chunksAborted.increment();
    }

    public void sectionInspected() {
        sectionsInspected.increment();
    }

    public void sectionChanged() {
        sectionsChanged.increment();
    }

    public void sectionFastPath() {
        sectionsFastPath.increment();
    }

    public void sectionsFastPath(int n) {
        sectionsFastPath.add(n);
    }

    public void sectionRepacked() {
        sectionsRepacked.increment();
    }

    public void sectionsRepacked(int n) {
        sectionsRepacked.add(n);
    }

    public void addPaletteEntriesTransformed(long n) {
        paletteEntriesTransformed.add(n);
    }

    public void paletteEntryInspected() {
        paletteEntriesInspected.increment();
    }

    public void paletteEntryTransformed() {
        paletteEntriesTransformed.increment();
    }

    public void blockPositionsTransformed(long n) {
        blockPositionsTransformed.add(n);
    }

    public void propertyDropped() {
        propertiesDropped.increment();
    }

    /**
     * A serialized state of a recognized legacy id was encountered (any class, migrated or not).
     * Per-class block counts are updated for every class; the held-back/unrecognized aggregate
     * counters track only their respective classes.
     */
    public void encounter(MigrationClass cls) {
        classBlockCounts(cls).increment();
        if (cls == MigrationClass.UNRECOGNIZED) {
            unrecognizedIdEncounters.increment();
        } else if (isHeldBack(cls)) {
            heldBackEncounters.increment();
        }
    }

    /**
     * A serialized state of a <em>globally missing</em> id was encountered (no rule, no
     * held-back entry, absent from the current registry snapshot — it will decode to air).
     * The <strong>block position count</strong> for the referencing palette index is added
     * (one palette entry can represent up to 4,096 positions), so the aggregate and the
     * per-class count both measure block occurrences, not palette entries.
     */
    public void globalMissingOccurrence(int positions) {
        globalMissingOccurrences.add(positions);
        classBlockCounts(MigrationClass.GLOBAL_MISSING).add(positions);
    }

    /** Classes that are recognized but deliberately NOT auto-migrated in the initial configuration. */
    public static boolean isHeldBack(MigrationClass cls) {
        return cls == MigrationClass.SAFE_SPOT_CHECK
                || cls == MigrationClass.MANUAL_REVIEW
                || cls == MigrationClass.NEEDS_FALLBACK
                || cls == MigrationClass.UNCLASSIFIED;
    }

    public void error() {
        errors.increment();
    }

    private LongAdder classBlockCounts(MigrationClass cls) {
        return classBlockCounts.computeIfAbsent(cls, c -> new LongAdder());
    }

    // ------------------------------------------------------------------
    // snapshot access (for /stats and reports)
    // ------------------------------------------------------------------

    public long chunksInspected() {
        return chunksInspected.sum();
    }

    public long chunksChanged() {
        return chunksChanged.sum();
    }

    public long chunksAborted() {
        return chunksAborted.sum();
    }

    public long sectionsInspected() {
        return sectionsInspected.sum();
    }

    public long sectionsChanged() {
        return sectionsChanged.sum();
    }

    public long sectionsFastPath() {
        return sectionsFastPath.sum();
    }

    public long sectionsRepacked() {
        return sectionsRepacked.sum();
    }

    public long paletteEntriesInspected() {
        return paletteEntriesInspected.sum();
    }

    public long paletteEntriesTransformed() {
        return paletteEntriesTransformed.sum();
    }

    public long blockPositionsTransformed() {
        return blockPositionsTransformed.sum();
    }

    public long propertiesDropped() {
        return propertiesDropped.sum();
    }

    public long unrecognizedEncounters() {
        return unrecognizedIdEncounters.sum();
    }

    public long heldBackEncounters() {
        return heldBackEncounters.sum();
    }

    /**
     * Total block-position occurrences of globally missing ids (ids absent from the current
     * registry that no pack claims; 1.21.1 decodes them to air). Distinct-ID count is owned by
     * the encounter reporter ({@link EncounterReporter#idCountForClass(MigrationClass)}).
     */
    public long globalMissingOccurrences() {
        return globalMissingOccurrences.sum();
    }

    public long errors() {
        return errors.sum();
    }

    public long classBlockCount(MigrationClass cls) {
        LongAdder a = classBlockCounts.get(cls);
        return a == null ? 0 : a.sum();
    }

    public Map<MigrationClass, Long> classBlockCountSnapshot() {
        Map<MigrationClass, Long> out = new TreeMap<>();
        for (Map.Entry<MigrationClass, LongAdder> e : classBlockCounts.entrySet()) {
            out.put(e.getKey(), e.getValue().sum());
        }
        return out;
    }
}
