package com.ashley.blockmigrator.migration.palette;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ashley.blockmigrator.TestSupport;
import com.ashley.blockmigrator.migration.EncounterReporter;
import com.ashley.blockmigrator.migration.MigrationClass;
import com.ashley.blockmigrator.migration.MigrationStatistics;
import com.ashley.blockmigrator.migration.compile.MigrationPackCompiler;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * End-to-end chunk NBT migration tests: real packs compiled through the real validator/compiler,
 * real section NBT, full position-level verification. These are the safety-gate tests for the
 * N:1 repack path and per-section transaction failure.
 */
class PaletteMigratorTest {

    @BeforeAll
    static void setup() {
        TestSupport.ensureBootstrapped();
    }

    // ------------------------------------------------------------------
    // NBT helpers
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

    private static long[] data(int[] values, int n) {
        return PaletteRepacker.pack(values, PaletteRepacker.widthFor(n));
    }

    private static int[] values(int n, int seed) {
        int[] v = new int[4096];
        for (int k = 0; k < 4096; k++) {
            v[k] = (k % n + (k / n) * 3) % n; // full coverage of 0..n-1
        }
        return v;
    }

    private static BlockStateTag id(String s) {
        return BlockStateTag.ofId(s);
    }

    /** Compiles a single test pack (no required mods) into its published set. */
    private static MigrationPackCompiler.CompileResult compilePack(String json) {
        MigrationPackSchema.Result r = MigrationPackSchema.parse("palette-test.json", json);
        assertTrue(!r.isError(), () -> "pack must parse: " + (r.isError() ? r.error() : ""));
        return MigrationPackCompiler.compile(List.of(r.pack()), Set.of(), 10);
    }

    private static PaletteMigrator.ChunkOutcome migrate(CompoundTag chunkTag, MigrationPackCompiler.CompileResult cr) {
        MigrationStatistics stats = cr.set().statistics();
        return PaletteMigrator.migrateChunk("minecraft:overworld", 3, -7, chunkTag, cr.set(), stats,
                stats.encounters(), cr.set().fallbackTag(), false);
    }

    /** Decodes all 4096 positions of a section through our unpacker + palette. */
    private static List<BlockStateTag> decode(CompoundTag section) {
        CompoundTag bs = section.getCompound("block_states");
        ListTag pal = bs.getList("palette", Tag.TAG_COMPOUND);
        int n = pal.size();
        List<BlockStateTag> states = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            states.add(BlockStateTag.fromNbt(pal.getCompound(i)));
        }
        if (n == 1) {
            List<BlockStateTag> all = new ArrayList<>(4096);
            for (int k = 0; k < 4096; k++) {
                all.add(states.get(0));
            }
            return all;
        }
        long[] d = PaletteRepacker.readData(bs.get("data"), n);
        int[] idx = PaletteRepacker.unpack(d, PaletteRepacker.widthFor(n));
        List<BlockStateTag> all = new ArrayList<>(4096);
        for (int k : idx) {
            all.add(states.get(k));
        }
        return all;
    }

    private static CompoundTag sectionAt(CompoundTag chunkTag, int i) {
        return chunkTag.getList("sections", Tag.TAG_COMPOUND).getCompound(i);
    }

    // ------------------------------------------------------------------
    // fast path (1:1 rename, no duplicates)
    // ------------------------------------------------------------------

    @Test
    void simpleRenameIsFastPathAndLeavesDataUntouched() {
        var cr = compilePack("""
                {"format_version": 1, "id": "t", "version": 1,
                 "rules": [{"from": "chipped:old_stone", "to": "minecraft:stone"}]}
                """);
        List<BlockStateTag> pal = List.of(id("chipped:old_stone"), id("minecraft:dirt"));
        int n = 2;
        int[] vals = values(n, 1);
        long[] oldData = data(vals, n);
        CompoundTag sec = section(0, pal, oldData);
        CompoundTag chunk = chunk(sec);

        var out = migrate(chunk, cr);
        assertTrue(out.changed());
        assertFalse(out.aborted());
        assertEquals(1, out.sectionsChanged());
        assertEquals(1, out.fastPathSections());
        assertEquals(0, out.repackedSections());
        assertEquals(1, out.entriesTransformed());
        // only positions holding entry 0 changed; dirt positions are untouched
        long expectedChanged = 0;
        for (int v : vals) {
            if (v == 0) {
                expectedChanged++;
            }
        }
        assertEquals(expectedChanged, out.positionsTransformed());
        assertTrue(out.errors().isEmpty());

        CompoundTag newSec = sectionAt(chunk, 0);
        ListTag newPal = newSec.getCompound("block_states").getList("palette", Tag.TAG_COMPOUND);
        assertEquals("minecraft:stone", newPal.getCompound(0).getString("Name"));
        assertEquals("minecraft:dirt", newPal.getCompound(1).getString("Name"));
        // packed data must be byte-identical (fast path never touches it)
        assertArrayEquals(oldData, newSec.getCompound("block_states").getLongArray("data"));
        // positions decode to the expected states
        List<BlockStateTag> decoded = decode(newSec);
        for (int k = 0; k < 4096; k++) {
            assertEquals(vals[k] == 0 ? id("minecraft:stone") : id("minecraft:dirt"), decoded.get(k));
        }
    }

    @Test
    void fastPathSingleEntryPaletteKeepsDataAbsent() {
        var cr = compilePack("""
                {"format_version": 1, "id": "t", "version": 1,
                 "rules": [{"from": "chipped:solo", "to": "minecraft:stone"}]}
                """);
        CompoundTag sec = section(0, List.of(id("chipped:solo")), null); // no data field
        CompoundTag chunk = chunk(sec);
        var out = migrate(chunk, cr);
        assertTrue(out.changed());
        assertEquals(1, out.fastPathSections());
        CompoundTag bs = sectionAt(chunk, 0).getCompound("block_states");
        assertEquals("minecraft:stone", bs.getList("palette", Tag.TAG_COMPOUND).getCompound(0).getString("Name"));
        assertFalse(bs.contains("data"), "single-entry section must not gain a data field");
        assertEquals(4096, out.positionsTransformed());
    }

    // ------------------------------------------------------------------
    // N:1 repack (the safety-critical path)
    // ------------------------------------------------------------------

    @Test
    void manyToOneMergeRewritesAllPositions() {
        var cr = compilePack("""
                {"format_version": 1, "id": "t", "version": 1,
                 "rules": [
                   {"from": "chipped:a1", "to": "minecraft:stone"},
                   {"from": "chipped:a2", "to": "minecraft:stone"},
                   {"from": "chipped:a3", "to": "minecraft:stone"}
                 ]}
                """);
        List<BlockStateTag> pal =
                List.of(id("chipped:a1"), id("minecraft:dirt"), id("chipped:a2"), id("chipped:a3"));
        int n = 4;
        int[] vals = values(n, 2);
        CompoundTag chunk = chunk(section(1, pal, data(vals, n)));

        var out = migrate(chunk, cr);
        assertTrue(out.changed());
        assertEquals(1, out.repackedSections());
        assertEquals(0, out.fastPathSections());
        assertTrue(out.errors().isEmpty(), () -> out.errors().toString());

        CompoundTag bs = sectionAt(chunk, 0).getCompound("block_states");
        ListTag newPal = bs.getList("palette", Tag.TAG_COMPOUND);
        assertEquals(2, newPal.size(), "three entries merged into one");
        assertEquals("minecraft:stone", newPal.getCompound(0).getString("Name"));
        assertEquals("minecraft:dirt", newPal.getCompound(1).getString("Name"));
        assertEquals(PaletteRepacker.longCountFor(4), bs.getLongArray("data").length);

        List<BlockStateTag> decoded = decode(sectionAt(chunk, 0));
        for (int k = 0; k < 4096; k++) {
            int v = vals[k];
            BlockStateTag expected = (v == 1) ? id("minecraft:dirt") : id("minecraft:stone");
            assertEquals(expected, decoded.get(k), "position " + k);
        }
        // every position changed except those already dirt
        long changed = 0;
        for (int v : vals) {
            if (v != 1) {
                changed++;
            }
        }
        assertEquals(changed, out.positionsTransformed());
    }

    @Test
    void mergeToSingleStateDropsDataField() {
        var cr = compilePack("""
                {"format_version": 1, "id": "t", "version": 1,
                 "rules": [{"from": "chipped:gone", "to": "minecraft:dirt"}]}
                """);
        List<BlockStateTag> pal = List.of(id("minecraft:dirt"), id("chipped:gone"));
        int[] vals = values(2, 3);
        CompoundTag chunk = chunk(section(0, pal, data(vals, 2)));

        var out = migrate(chunk, cr);
        assertEquals(1, out.repackedSections());
        CompoundTag bs = sectionAt(chunk, 0).getCompound("block_states");
        assertEquals(1, bs.getList("palette", Tag.TAG_COMPOUND).size());
        assertEquals("minecraft:dirt", bs.getList("palette", Tag.TAG_COMPOUND).getCompound(0).getString("Name"));
        assertFalse(bs.contains("data"));
    }

    @Test
    void widthShrinksAcrossSixteenBoundaryOnMerge() {
        var cr = compilePack("""
                {"format_version": 1, "id": "t", "version": 1,
                 "rules": [{"from": "chipped:extra", "to": "minecraft:stone"}]}
                """);
        // 17 entries (5 bits); entry 16 merges into entry 0 -> 16 entries (4 bits)
        List<BlockStateTag> pal = new ArrayList<>();
        for (int i = 0; i < 16; i++) {
            pal.add(i == 0 ? id("minecraft:stone") : id("chipped:s" + i));
        }
        pal.add(id("chipped:extra")); // only entry 16 migrates; entries 1..15 stay distinct
        // make entries 1..15 distinct non-migrating ids
        int n = 17;
        int[] vals = values(n, 4);
        CompoundTag chunk = chunk(section(0, pal, data(vals, n)));
        // note: entries 1..15 are chipped:s1..s15 with no rules => they stay as-is
        var out = migrate(chunk, cr);
        assertTrue(out.changed());
        assertEquals(1, out.repackedSections());
        CompoundTag bs = sectionAt(chunk, 0).getCompound("block_states");
        assertEquals(16, bs.getList("palette", Tag.TAG_COMPOUND).size());
        assertEquals(PaletteRepacker.longCountFor(4), bs.getLongArray("data").length, "16 entries serialize at 4 bits");

        // verify every position
        List<BlockStateTag> decoded = decode(sectionAt(chunk, 0));
        for (int k = 0; k < 4096; k++) {
            int v = vals[k];
            BlockStateTag expected = (v == 0 || v == 16) ? id("minecraft:stone") : id("chipped:s" + v);
            assertEquals(expected, decoded.get(k), "position " + k);
        }
    }

    @Test
    void sameIdDifferentPropertiesDoNotCollapse() {
        var cr = compilePack("""
                {"format_version": 1, "id": "t", "version": 1,
                 "rules": [
                   {"from": "chipped:door_n", "to": "minecraft:oak_door",
                    "properties": {"rename": {"dir": "facing"}}},
                   {"from": "chipped:door_s", "to": "minecraft:oak_door",
                    "properties": {"rename": {"dir": "facing"}}}
                 ]}
                """);
        BlockStateTag dn = BlockStateTag.of("chipped:door_n", java.util.Map.of("dir", net.minecraft.nbt.StringTag.valueOf("north")));
        BlockStateTag ds = BlockStateTag.of("chipped:door_s", java.util.Map.of("dir", net.minecraft.nbt.StringTag.valueOf("south")));
        List<BlockStateTag> pal = List.of(dn, ds);
        int[] vals = values(2, 5);
        CompoundTag chunk = chunk(section(0, pal, data(vals, 2)));

        var out = migrate(chunk, cr);
        assertTrue(out.changed());
        assertEquals(1, out.fastPathSections(), "2 distinct target states => identity remap => fast path");
        CompoundTag bs = sectionAt(chunk, 0).getCompound("block_states");
        assertEquals(2, bs.getList("palette", Tag.TAG_COMPOUND).size());
        // properties renamed onto the target
        ListTag newPal = bs.getList("palette", Tag.TAG_COMPOUND);
        assertEquals("north", newPal.getCompound(0).getCompound("Properties").getString("facing"));
        assertEquals("south", newPal.getCompound(1).getCompound("Properties").getString("facing"));
        List<BlockStateTag> decoded = decode(sectionAt(chunk, 0));
        for (int k = 0; k < 4096; k++) {
            BlockStateTag expected = vals[k] == 0
                    ? BlockStateTag.of("minecraft:oak_door", java.util.Map.of("facing", net.minecraft.nbt.StringTag.valueOf("north")))
                    : BlockStateTag.of("minecraft:oak_door", java.util.Map.of("facing", net.minecraft.nbt.StringTag.valueOf("south")));
            assertEquals(expected, decoded.get(k));
        }
    }

    @Test
    void propertiesInvalidOnTargetAreDroppedInMigration() {
        var cr = compilePack("""
                {"format_version": 1, "id": "t", "version": 1,
                 "rules": [{"from": "chipped:door", "to": "minecraft:oak_door",
                            "properties": {"auto_preserve": true}}]}
                """);
        BlockStateTag src = BlockStateTag.of("chipped:door", java.util.Map.of(
                "facing", net.minecraft.nbt.StringTag.valueOf("east"),
                "ancient_bit", net.minecraft.nbt.StringTag.valueOf("1")));
        CompoundTag chunk = chunk(section(0, List.of(src, id("minecraft:dirt")), data(values(2, 6), 2)));
        var out = migrate(chunk, cr);
        assertTrue(out.changed());
        ListTag newPal = sectionAt(chunk, 0).getCompound("block_states").getList("palette", Tag.TAG_COMPOUND);
        CompoundTag e0 = newPal.getCompound(0);
        assertEquals("minecraft:oak_door", e0.getString("Name"));
        assertEquals("east", e0.getCompound("Properties").getString("facing"));
        assertTrue(!e0.getCompound("Properties").contains("ancient_bit"));
    }

    // ------------------------------------------------------------------
    // no-op and idempotence
    // ------------------------------------------------------------------

    @Test
    void chunkWithoutLegacyIdsIsUntouched() {
        var cr = compilePack("""
                {"format_version": 1, "id": "t", "version": 1,
                 "rules": [{"from": "chipped:old_stone", "to": "minecraft:stone"}]}
                """);
        CompoundTag chunk = chunk(section(0, List.of(id("minecraft:stone"), id("minecraft:dirt")), data(values(2, 7), 2)));
        CompoundTag before = chunk.copy();
        var out = migrate(chunk, cr);
        assertFalse(out.changed());
        assertEquals(0, out.sectionsChanged());
        assertEquals(before, chunk);
    }

    @Test
    void secondPassIsANoOp() {
        var cr = compilePack("""
                {"format_version": 1, "id": "t", "version": 1,
                 "rules": [{"from": "chipped:a1", "to": "minecraft:stone"},
                            {"from": "chipped:a2", "to": "minecraft:stone"}]}
                """);
        CompoundTag chunk = chunk(section(0,
                List.of(id("chipped:a1"), id("chipped:a2"), id("minecraft:dirt")), data(values(3, 8), 3)));
        var out1 = migrate(chunk, cr);
        assertTrue(out1.changed());
        CompoundTag afterFirst = chunk.copy();
        var out2 = migrate(chunk, cr);
        assertFalse(out2.changed(), "migrated ids are modern; one pass per load, no chaining");
        assertEquals(afterFirst, chunk);
    }

    // ------------------------------------------------------------------
    // ABORT_CHUNK and transaction failure
    // ------------------------------------------------------------------

    @Test
    void abortChunkLeavesWholeChunkUntouched() {
        var cr = compilePack("""
                {"format_version": 1, "id": "t", "version": 1,
                 "policies": {"MANUAL_REVIEW": "ABORT_CHUNK"},
                 "rules": [
                   {"from": "chipped:manual", "action": "report", "migration_class": "MANUAL_REVIEW"},
                   {"from": "chipped:old_stone", "to": "minecraft:stone"}
                 ]}
                """);
        CompoundTag chunk = chunk(
                section(0, List.of(id("chipped:old_stone"), id("minecraft:dirt")), data(values(2, 9), 2)),
                section(1, List.of(id("chipped:manual"), id("minecraft:grass_block")), data(values(2, 10), 2)));
        CompoundTag before = chunk.copy();
        var out = migrate(chunk, cr);
        assertTrue(out.aborted());
        assertFalse(out.changed());
        assertEquals(0, out.sectionsChanged());
        assertEquals(before, chunk, "ABORT_CHUNK must leave the entire chunk byte-identical");
    }

    @Test
    void transactionFailurePreservesOnlyTheBrokenSection() {
        var cr = compilePack("""
                {"format_version": 1, "id": "t", "version": 1,
                 "rules": [
                   {"from": "chipped:ok", "to": "minecraft:stone"},
                   {"from": "chipped:broken", "to": "minecraft:dirt"}
                 ]}
                """);
        // section 0: well-formed, migrates. section 1: data has the wrong length (corrupt).
        CompoundTag good = section(0, List.of(id("chipped:ok"), id("minecraft:grass_block")), data(values(2, 11), 2));
        CompoundTag broken = section(1, List.of(id("chipped:broken"), id("minecraft:grass_block")),
                new long[PaletteRepacker.longCountFor(4) - 1]); // wrong length for 2 entries
        CompoundTag chunk = chunk(good, broken);
        CompoundTag before = chunk.copy();

        var out = migrate(chunk, cr);
        assertTrue(out.changed(), "the good section must still migrate");
        assertEquals(1, out.sectionsChanged());
        assertEquals(1, out.malformedSections());
        assertEquals(1, out.errors().size());
        assertFalse(out.aborted(), "a section failure must not abort the chunk");

        // good section migrated
        assertEquals("minecraft:stone",
                sectionAt(chunk, 0).getCompound("block_states").getList("palette", Tag.TAG_COMPOUND)
                        .getCompound(0).getString("Name"));
        // broken section untouched (byte-identical to before)
        assertEquals(before.getList("sections", Tag.TAG_COMPOUND).getCompound(1), sectionAt(chunk, 1));
    }

    @Test
    void malformedSingleEntrySectionIsStillMigratable() {
        // A single-entry palette legitimately has no data; a missing data tag with n>1 is
        // malformed and must not crash or corrupt.
        var cr = compilePack("""
                {"format_version": 1, "id": "t", "version": 1,
                 "rules": [{"from": "chipped:x", "to": "minecraft:stone"}]}
                """);
        CompoundTag sec = section(0, List.of(id("chipped:x"), id("minecraft:dirt")), null); // missing data, n=2
        CompoundTag chunk = chunk(sec);
        var out = migrate(chunk, cr);
        assertEquals(1, out.malformedSections());
        assertTrue(!out.changed());
        assertTrue(!out.errors().isEmpty());
        // section left untouched
        assertEquals("chipped:x", sectionAt(chunk, 0).getCompound("block_states")
                .getList("palette", Tag.TAG_COMPOUND).getCompound(0).getString("Name"));
    }

    // ------------------------------------------------------------------
    // encounters
    // ------------------------------------------------------------------

    @Test
    void heldBackAndUnrecognizedEncountersAreRecordedWithSamples() {
        var cr = compilePack("""
                {"format_version": 1, "id": "t", "version": 1,
                 "rules": [{"from": "chipped:old_stone", "to": "minecraft:stone"}],
                 "legacy_ids": [{"id": "chipped:held", "migration_class": "SAFE_SPOT_CHECK"}]}
                """);
        CompoundTag chunk = chunk(
                section(0, List.of(id("chipped:held"), id("chipped:unknown_thing"), id("minecraft:dirt")), data(values(3, 12), 3)),
                section(2, List.of(id("chipped:held"), id("minecraft:stone")), data(values(2, 13), 2)));
        var out = migrate(chunk, cr);
        assertFalse(out.changed()); // report-only ids never modify the chunk
        assertTrue(!out.aborted());

        EncounterReporter enc = cr.set().statistics().encounters();
        assertNotNull(enc.record("chipped:held"));
        assertEquals(MigrationClass.SAFE_SPOT_CHECK, enc.record("chipped:held").classification());
        assertEquals(2L, enc.record("chipped:held").occurrences(), "one palette entry in each of two sections");
        // one chunk sample per chunk, carrying every affected section Y
        assertEquals(1, enc.record("chipped:held").samples().size());
        EncounterReporter.ChunkSample sample0 = enc.record("chipped:held").samples().get(0);
        assertEquals(java.util.List.of(0, 2), sample0.sections());
        assertEquals(2L, sample0.occurrences());
        assertEquals("minecraft:overworld", sample0.dimension());
        assertEquals(3, sample0.x());
        assertEquals(-7, sample0.z());

        // chipped:unknown_thing is claimed by no rule/legacy entry and is absent from the
        // registry snapshot (the plain test JVM only has vanilla blocks): GLOBAL_MISSING,
        // counted in block positions (values(3, 12) puts 1,365 positions on index 1).
        assertNotNull(enc.record("chipped:unknown_thing"));
        assertEquals(MigrationClass.GLOBAL_MISSING, enc.record("chipped:unknown_thing").classification());
        assertEquals(1365L, enc.record("chipped:unknown_thing").occurrences());
        assertEquals(Boolean.FALSE,
                enc.record("chipped:unknown_thing").metadata().get("currently_registered"));

        // modern blocks are NOT reported as globally missing
        assertNull(enc.record("minecraft:dirt"));
        assertNull(enc.record("minecraft:stone"));
    }

    @Test
    void migratedEncountersAreCountedPerEntry() {
        var cr = compilePack("""
                {"format_version": 1, "id": "t", "version": 1,
                 "rules": [{"from": "chipped:old_stone", "to": "minecraft:stone", "migration_class": "SAFE_AUTO"}]}
                """);
        CompoundTag chunk = chunk(
                section(0, List.of(id("chipped:old_stone"), id("minecraft:dirt")), data(values(2, 14), 2)),
                section(1, List.of(id("chipped:old_stone"), id("minecraft:grass_block")), data(values(2, 15), 2)));
        var out = migrate(chunk, cr);
        assertTrue(out.changed());
        EncounterReporter enc = cr.set().statistics().encounters();
        var rec = enc.record("chipped:old_stone");
        assertNotNull(rec);
        assertEquals(2, rec.occurrences());
        assertTrue(rec.migratedSeen(), "migrated encounters must be flagged");
    }

    // ------------------------------------------------------------------
    // multi-section chunk
    // ------------------------------------------------------------------

    @Test
    void mixedSectionsMigrateIndependently() {
        var cr = compilePack("""
                {"format_version": 1, "id": "t", "version": 1,
                 "rules": [
                   {"from": "chipped:old_stone", "to": "minecraft:stone"},
                   {"from": "chipped:a", "to": "minecraft:dirt"},
                   {"from": "chipped:b", "to": "minecraft:dirt"}
                 ]}
                """);
        CompoundTag s0 = section(0, List.of(id("chipped:old_stone"), id("minecraft:grass_block")), data(values(2, 16), 2));
        CompoundTag s1 = section(1, List.of(id("chipped:a"), id("chipped:b")), data(values(2, 17), 2)); // N:1
        CompoundTag s2 = section(2, List.of(id("minecraft:stone")), null); // no work
        CompoundTag chunk = chunk(s0, s1, s2);
        var out = migrate(chunk, cr);
        assertTrue(out.changed());
        assertEquals(2, out.sectionsChanged());
        assertEquals(1, out.fastPathSections());
        assertEquals(1, out.repackedSections());
        assertEquals(0, out.malformedSections());
        // s2 untouched
        CompoundTag beforeS2 = chunk.getList("sections", Tag.TAG_COMPOUND).getCompound(2);
        assertEquals("minecraft:stone",
                sectionAt(chunk, 2).getCompound("block_states").getList("palette", Tag.TAG_COMPOUND)
                        .getCompound(0).getString("Name"));
        assertNotNull(beforeS2);
        List<BlockStateTag> d1 = decode(sectionAt(chunk, 1));
        for (BlockStateTag s : d1) {
            assertEquals(id("minecraft:dirt"), s);
        }
    }

    @Test
    void chunkWithoutSectionsListIsIgnored() {
        var cr = compilePack("""
                {"format_version": 1, "id": "t", "version": 1,
                 "rules": [{"from": "chipped:x", "to": "minecraft:stone"}]}
                """);
        CompoundTag chunk = new CompoundTag(); // no "sections"
        var out = migrate(chunk, cr);
        assertFalse(out.changed());
        assertTrue(out.sectionsInspected() == 0);
    }

    @Test
    void statsAccumulate() {
        var cr = compilePack("""
                {"format_version": 1, "id": "t", "version": 1,
                 "rules": [
                   {"from": "chipped:old_stone", "to": "minecraft:stone"},
                   {"from": "chipped:a", "to": "minecraft:dirt"},
                   {"from": "chipped:b", "to": "minecraft:dirt"}
                 ]}
                """);
        CompoundTag chunk = chunk(
                section(0, List.of(id("chipped:old_stone"), id("minecraft:dirt")), data(values(2, 18), 2)),
                section(1, List.of(id("chipped:a"), id("chipped:b")), data(values(2, 19), 2)));
        migrate(chunk, cr);
        MigrationStatistics st = cr.set().statistics();
        assertEquals(1, st.chunksInspected());
        assertEquals(1, st.chunksChanged());
        assertEquals(2, st.sectionsInspected());
        assertEquals(2, st.sectionsChanged());
        assertEquals(1, st.sectionsFastPath());
        assertEquals(1, st.sectionsRepacked());
        assertTrue(st.paletteEntriesTransformed() >= 3);
    }
}
