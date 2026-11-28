package com.ashley.blockmigrator.migration.compile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ashley.blockmigrator.TestSupport;
import com.ashley.blockmigrator.migration.EncounterPolicy;
import com.ashley.blockmigrator.migration.EncounterReporter;
import com.ashley.blockmigrator.migration.MigrationClass;
import com.ashley.blockmigrator.migration.MigrationStatistics;
import com.ashley.blockmigrator.migration.palette.PaletteMigrator;
import com.ashley.blockmigrator.migration.palette.PaletteRepacker;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Snapshot-fixture tests for GLOBAL missing detection. A plain test JVM bootstraps only the
 * vanilla registry, so the "a modded id that still exists in the current registry" case is
 * exercised with a hand-built immutable snapshot that carries extra {@code testmod:} ids — the
 * same {@code modernBlockIds.contains(id)} the hot path performs.
 */
class GlobalMissingSnapshotFixtureTest {

    @BeforeAll
    static void setup() {
        TestSupport.ensureBootstrapped();
    }

    // ------------------------------------------------------------------
    // minimal NBT helpers
    // ------------------------------------------------------------------

    private static CompoundTag section(int y, List<BlockStateTag> palette, long[] data) {
        CompoundTag sec = new CompoundTag();
        sec.putByte("Y", (byte) y);
        CompoundTag bs = new CompoundTag();
        ListTag pal = new ListTag();
        for (BlockStateTag t : palette) {
            pal.add(t.toNbt());
        }
        bs.put("palette", pal);
        if (data != null) {
            bs.putLongArray("data", data);
        }
        sec.put("block_states", bs);
        sec.put("biomes", new CompoundTag());
        sec.putByte("lights", (byte) 0);
        return sec;
    }

    private static CompoundTag chunk(CompoundTag... sections) {
        CompoundTag c = new CompoundTag();
        ListTag list = new ListTag();
        for (CompoundTag s : sections) {
            list.add(s);
        }
        c.put("sections", list);
        return c;
    }

    /** Full-coverage 4,096 values over n entries (every index hit exactly 4096/n times). */
    private static long[] balancedData(int n) {
        int[] v = new int[4096];
        for (int k = 0; k < 4096; k++) {
            v[k] = (k % n + (k / n) * 3) % n;
        }
        return PaletteRepacker.pack(v, PaletteRepacker.widthFor(n));
    }

    private static BlockStateTag id(String s) {
        return BlockStateTag.ofId(s);
    }

    private static CompiledMigrationSet fixtureSet(Set<String> modernIds, MigrationStatistics stats) {
        EncounterReporter enc = new EncounterReporter(10);
        stats.bindEncounters(enc);
        return new CompiledMigrationSet(
                Map.of(), Map.of(), Set.of(), modernIds, List.of(), stats,
                null, null, true, EncounterPolicy.REPORT, null, 0);
    }

    // ------------------------------------------------------------------

    /**
     * Task scenario "existing modded id": a registry-snapshot fixture containing a non-vanilla
     * namespace id. That id must NOT be GLOBAL_MISSING (registry existence is authoritative);
     * an id in the same namespace that is absent from the snapshot MUST be.
     */
    @Test
    void existingModdedIdInSnapshotIsNotGlobalMissing() {
        Set<String> modern = new HashSet<>();
        for (var e : BuiltInRegistries.BLOCK.entrySet()) {
            modern.add(e.getKey().location().toString());
        }
        modern.add("testmod:existing_block");
        modern.add("create:valid_current_block");

        MigrationStatistics stats = new MigrationStatistics();
        CompiledMigrationSet set = fixtureSet(modern, stats);
        EncounterReporter enc = stats.encounters();

        CompoundTag chunk = chunk(section(0, List.of(
                id("testmod:existing_block"),
                id("create:valid_current_block"),
                id("testmod:missing_block"),
                id("minecraft:stone")),
                balancedData(4)));
        PaletteMigrator.ChunkOutcome out =
                PaletteMigrator.migrateChunk("minecraft:overworld", 1, 2, chunk, set, stats, enc, null, false);
        assertTrue(!out.changed()); // REPORT policy

        assertNull(enc.record("testmod:existing_block"),
                "a modded id present in the registry snapshot must never be reported");
        assertNull(enc.record("create:valid_current_block"));
        assertNull(enc.record("minecraft:stone"));

        EncounterReporter.EncounterRecord rec = enc.record("testmod:missing_block");
        assertNotNull(rec, "an id absent from the snapshot must be reported");
        assertEquals(MigrationClass.GLOBAL_MISSING, rec.classification());
        assertEquals(1024L, rec.occurrences(), "balanced 4-entry palette: 4096/4 positions");
        assertEquals(1024L, stats.globalMissingOccurrences());
    }

    /**
     * The compiler builds the snapshot from the ENTIRE current registry (all namespaces). In
     * the plain test JVM that means every vanilla block — and nothing else.
     */
    @Test
    void compilerSnapshotCoversEveryModernBlockInAllNamespaces() {
        MigrationPackSchema.Result r = MigrationPackSchema.parse("fixture.json", """
                {"format_version": 1, "id": "t", "version": 1,
                 "rules": [{"from": "chipped:old_stone", "to": "minecraft:stone"}]}
                """);
        assertTrue(!r.isError(), () -> "pack must parse: " + (r.isError() ? r.error() : ""));
        CompiledMigrationSet set = MigrationPackCompiler.compile(
                List.of(r.pack()), Set.of(), 10).set();

        assertTrue(set.globalMissingDetectionEnabled());
        assertTrue(set.modernBlockIdCount() >= 100, "vanilla 1.21.1 has hundreds of blocks");
        assertTrue(set.isModern("minecraft:stone"));
        assertTrue(set.isModern("minecraft:air"));
        assertTrue(set.isModern("minecraft:barrier"));
        assertTrue(set.isModern("minecraft:grass_block"));
        assertFalse(set.isModern("nope:nothing"));
        assertFalse(set.isModern("chipped:anything"), "the test JVM has no Chipped blocks");
        // every single registered id made it into the snapshot
        for (var e : BuiltInRegistries.BLOCK.entrySet()) {
            assertTrue(set.isModern(e.getKey().location().toString()));
        }
    }

    /**
     * An empty registry snapshot (registry not populated yet at compile time) disables
     * detection instead of flagging every id as missing — no false positives.
     */
    @Test
    void emptySnapshotDisablesDetectionInsteadOfFlaggingEverything() {
        MigrationStatistics stats = new MigrationStatistics();
        EncounterReporter enc = new EncounterReporter(10);
        stats.bindEncounters(enc);
        CompiledMigrationSet set = CompiledMigrationSet.empty(stats);
        assertFalse(set.globalMissingDetectionEnabled());

        CompoundTag chunk = chunk(section(0, List.of(id("removedmod:whatever")), null));
        PaletteMigrator.ChunkOutcome out =
                PaletteMigrator.migrateChunk("minecraft:overworld", 5, 6, chunk, set, stats, enc, null, false);

        assertTrue(!out.changed());
        assertNull(enc.record("removedmod:whatever"), "no false positives with detection disabled");
        assertEquals(0L, stats.globalMissingOccurrences());
        assertEquals(0, enc.idCountForClass(MigrationClass.GLOBAL_MISSING));
    }
}
