package com.ashley.blockmigrator.migration.palette;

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
import com.ashley.blockmigrator.migration.compile.MigrationPackCompiler;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Focused tests for <strong>GLOBAL missing block detection</strong>: any serialized block id in
 * any namespace that no migration rule/held-back entry claims and that is absent from the
 * compile-time snapshot of the current registry is classified {@code GLOBAL_MISSING} (1.21.1
 * decodes such ids to air) — with position-accurate occurrence counts, bounded samples, the
 * existing policy abstraction, and the JSON report section.
 *
 * <p>The plain test JVM bootstraps only the vanilla registry, so any non-{@code minecraft:} id
 * is "absent from the registry" here — exactly the removed-mod case this feature targets.
 */
class GlobalMissingDetectionTest {

    @BeforeAll
    static void setup() {
        TestSupport.ensureBootstrapped();
    }

    // ------------------------------------------------------------------
    // NBT helpers (same shape as PaletteMigratorTest, kept local for independence)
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

    private static BlockStateTag id(String s) {
        return BlockStateTag.ofId(s);
    }

    /** 4,096 values with exactly {@code on} positions on index 0, the rest on index 1. */
    private static int[] firstNOnZero(int on) {
        int[] v = new int[4096];
        for (int k = 0; k < 4096; k++) {
            v[k] = k < on ? 0 : 1;
        }
        return v;
    }

    private static MigrationPackCompiler.CompileResult compilePack(String json) {
        MigrationPackSchema.Result r = MigrationPackSchema.parse("global-missing-test.json", json);
        assertTrue(!r.isError(), () -> "pack must parse: " + (r.isError() ? r.error() : ""));
        return MigrationPackCompiler.compile(List.of(r.pack()), Set.of(), 10);
    }

    private static MigrationPackCompiler.CompileResult compilePackWith(
            String json, EncounterPolicy policy, BlockStateTag globalFallback) {
        MigrationPackSchema.Result r = MigrationPackSchema.parse("global-missing-test.json", json);
        assertTrue(!r.isError(), () -> "pack must parse: " + (r.isError() ? r.error() : ""));
        return MigrationPackCompiler.compile(List.of(r.pack()), Set.of(), 10, policy, globalFallback);
    }

    private static PaletteMigrator.ChunkOutcome migrate(CompoundTag chunkTag, MigrationPackCompiler.CompileResult cr) {
        MigrationStatistics stats = cr.set().statistics();
        return PaletteMigrator.migrateChunk("minecraft:overworld", 21, -8, chunkTag, cr.set(), stats,
                stats.encounters(), cr.set().fallbackTag(), false);
    }

    // ------------------------------------------------------------------
    // detection (the required scenarios)
    // ------------------------------------------------------------------

    /** Unknown namespace, absent from the registry snapshot -> GLOBAL_MISSING + exact positions. */
    @Test
    void unknownNamespaceMissingIdIsGlobalMissing() {
        var cr = compilePack("""
                {"format_version": 1, "id": "t", "version": 1,
                 "rules": [{"from": "chipped:old_stone", "to": "minecraft:stone"}]}
                """);
        // single-entry section: the missing id references all 4,096 positions
        CompoundTag chunk = chunk(section(4, List.of(id("removedmod:block_a")), null));
        var out = migrate(chunk, cr);

        assertTrue(!out.changed()); // REPORT policy leaves the chunk untouched
        assertTrue(!out.aborted());
        assertTrue(out.errors().isEmpty());

        EncounterReporter enc = cr.set().statistics().encounters();
        EncounterReporter.EncounterRecord rec = enc.record("removedmod:block_a");
        assertNotNull(rec, "the globally missing id must be recorded");
        assertEquals(MigrationClass.GLOBAL_MISSING, rec.classification());
        assertEquals("REPORT", rec.policy());
        assertEquals(4096L, rec.occurrences(), "one palette entry represents 4,096 positions");
        assertEquals(Boolean.FALSE, rec.metadata().get("currently_registered"));
        // bounded chunk sample with the affected section
        assertEquals(1, rec.samples().size());
        EncounterReporter.ChunkSample sample = rec.samples().get(0);
        assertEquals("minecraft:overworld", sample.dimension());
        assertEquals(21, sample.x());
        assertEquals(-8, sample.z());
        assertEquals(List.of(4), sample.sections());
        assertEquals(4096L, sample.occurrences());

        // aggregate statistics
        MigrationStatistics st = cr.set().statistics();
        assertEquals(4096L, st.globalMissingOccurrences());
        assertEquals(1, enc.idCountForClass(MigrationClass.GLOBAL_MISSING));
        // the chunk itself was left exactly as it was (no air substitution, no rewrite)
        assertEquals("removedmod:block_a",
                chunk.getList("sections", Tag.TAG_COMPOUND).getCompound(0)
                        .getCompound("block_states").getList("palette", Tag.TAG_COMPOUND)
                        .getCompound(0).getString("Name"));
    }

    /** Missing id from a KNOWN (pack-watched) namespace -> GLOBAL_MISSING (not silently skipped). */
    @Test
    void missingIdFromKnownNamespaceIsGlobalMissing() {
        var cr = compilePack("""
                {"format_version": 1, "id": "t", "version": 1,
                 "rules": [{"from": "chipped:old_stone", "to": "minecraft:stone"}]}
                """);
        CompoundTag chunk = chunk(
                section(0, List.of(id("chipped:not_a_current_block"), id("minecraft:dirt")),
                        data(firstNOnZero(100), 2)));
        migrate(chunk, cr);

        EncounterReporter enc = cr.set().statistics().encounters();
        EncounterReporter.EncounterRecord rec = enc.record("chipped:not_a_current_block");
        assertNotNull(rec);
        assertEquals(MigrationClass.GLOBAL_MISSING, rec.classification());
        assertEquals(100L, rec.occurrences());
        assertNull(enc.record("minecraft:dirt"), "valid modern blocks are never reported");
    }

    /** Valid modern ids (vanilla) are never GLOBAL_MISSING. */
    @Test
    void validModernIdsAreNotReported() {
        var cr = compilePack("""
                {"format_version": 1, "id": "t", "version": 1,
                 "rules": [{"from": "chipped:old_stone", "to": "minecraft:stone"}]}
                """);
        CompoundTag chunk = chunk(
                section(0, List.of(id("minecraft:stone")), null),
                section(1, List.of(id("minecraft:air")), null));
        var out = migrate(chunk, cr);

        assertTrue(!out.changed());
        MigrationStatistics st = cr.set().statistics();
        assertEquals(0L, st.globalMissingOccurrences());
        assertEquals(0, st.encounters().idCountForClass(MigrationClass.GLOBAL_MISSING));
        assertNull(st.encounters().record("minecraft:stone"));
        assertNull(st.encounters().record("minecraft:air"));
    }

    /**
     * A known held-back legacy id stays under its existing migration class — no duplicate
     * GLOBAL_MISSING record for the same id.
     */
    @Test
    void knownHeldBackIdReportsUnderItsClassNotGlobalMissing() {
        var cr = compilePack("""
                {"format_version": 1, "id": "t", "version": 1,
                 "rules": [{"from": "chipped:old_stone", "to": "minecraft:stone"}],
                 "legacy_ids": [{"id": "chipped:held_block", "migration_class": "SAFE_SPOT_CHECK"}]}
                """);
        CompoundTag chunk = chunk(
                section(0, List.of(id("chipped:held_block"), id("minecraft:dirt")),
                        data(firstNOnZero(50), 2)));
        var out = migrate(chunk, cr);

        assertTrue(!out.changed());
        EncounterReporter enc = cr.set().statistics().encounters();
        EncounterReporter.EncounterRecord rec = enc.record("chipped:held_block");
        assertNotNull(rec);
        assertEquals(MigrationClass.SAFE_SPOT_CHECK, rec.classification(),
                "known held-back ids keep their pack class");
        assertEquals(0, enc.idCountForClass(MigrationClass.GLOBAL_MISSING),
                "the same id must NOT also appear as GLOBAL_MISSING");
        // the held-back entry carries the compile-time currently_registered fact
        assertEquals(Boolean.FALSE, enc.record("chipped:held_block").metadata().get("currently_registered"));
    }

    /** Automatic migration wins: the id is migrated and never reported as GLOBAL_MISSING. */
    @Test
    void automaticMigrationIsNotGlobalMissing() {
        var cr = compilePack("""
                {"format_version": 1, "id": "t", "version": 1,
                 "rules": [{"from": "removedmod:a", "to": "minecraft:stone",
                             "migration_class": "SAFE_AUTO"}]}
                """);
        CompoundTag chunk = chunk(
                section(0, List.of(id("removedmod:a"), id("minecraft:dirt")),
                        data(firstNOnZero(200), 2)));
        var out = migrate(chunk, cr);

        assertTrue(out.changed());
        // the serialized state was rewritten
        assertEquals("minecraft:stone",
                chunk.getList("sections", Tag.TAG_COMPOUND).getCompound(0)
                        .getCompound("block_states").getList("palette", Tag.TAG_COMPOUND)
                        .getCompound(0).getString("Name"));
        EncounterReporter enc = cr.set().statistics().encounters();
        EncounterReporter.EncounterRecord rec = enc.record("removedmod:a");
        assertNotNull(rec);
        assertTrue(rec.migratedSeen());
        assertEquals(MigrationClass.SAFE_AUTO, rec.classification());
        assertEquals(0, enc.idCountForClass(MigrationClass.GLOBAL_MISSING),
                "a migrated id must not also be GLOBAL_MISSING");
    }

    /** One missing palette entry referenced 300 times counts 300 — not 1. */
    @Test
    void oneMissingEntryReferenced300TimesCounts300() {
        var cr = compilePack("""
                {"format_version": 1, "id": "t", "version": 1,
                 "rules": [{"from": "chipped:old_stone", "to": "minecraft:stone"}]}
                """);
        CompoundTag chunk = chunk(
                section(0, List.of(id("removedmod:table_3"), id("minecraft:stone")),
                        data(firstNOnZero(300), 2)));
        migrate(chunk, cr);

        EncounterReporter enc = cr.set().statistics().encounters();
        assertEquals(300L, enc.record("removedmod:table_3").occurrences(),
                "occurrences must count block positions, not palette entries");
        assertEquals(300L, cr.set().statistics().globalMissingOccurrences());
        assertEquals(1, enc.trackedIdCount());
    }

    // ------------------------------------------------------------------
    // thread safety (same bounded reporter model as held-back reporting)
    // ------------------------------------------------------------------

    @Test
    void globalMissingReportingIsThreadSafe() throws InterruptedException {
        var cr = compilePack("""
                {"format_version": 1, "id": "t", "version": 1,
                 "rules": [{"from": "chipped:old_stone", "to": "minecraft:stone"}]}
                """);
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        List<Throwable> failures = java.util.Collections.synchronizedList(new ArrayList<>());
        for (int t = 0; t < threads; t++) {
            final int chunkX = t;
            pool.submit(() -> {
                try {
                    start.await();
                    // each thread migrates its own chunk with the same missing id
                    CompoundTag c = chunk(section(3, List.of(id("removedmod:concurrent")), null));
                    migrate(c, cr);
                } catch (Throwable e) {
                    failures.add(e);
                } finally {
                    done.countDown();
                }
            });
        }
        start.countDown();
        assertTrue(done.await(30, TimeUnit.SECONDS), "all threads must finish");
        pool.shutdownNow();
        assertTrue(failures.isEmpty(), () -> "no thread may throw: " + failures);

        EncounterReporter enc = cr.set().statistics().encounters();
        assertEquals(1, enc.trackedIdCount());
        assertEquals(4096L * threads, enc.record("removedmod:concurrent").occurrences(),
                "concurrent position counts must add up exactly");
        assertEquals(4096L * threads, cr.set().statistics().globalMissingOccurrences());
        assertEquals(threads, enc.record("removedmod:concurrent").samples().size(),
                "one bounded chunk sample per chunk");
    }

    // ------------------------------------------------------------------
    // policy behaviour (existing policy abstraction, config-driven at compile time)
    // ------------------------------------------------------------------

    /** REPLACE_WITH_FALLBACK: the missing state is rewritten to the marker block. */
    @Test
    void replaceWithFallbackPolicyRewritesMissingStatesToTheMarker() {
        BlockStateTag barrier = BlockStateTag.ofId("minecraft:barrier");
        var cr = compilePackWith(
                """
                {"format_version": 1, "id": "t", "version": 1,
                 "rules": [{"from": "chipped:old_stone", "to": "minecraft:stone"}]}
                """,
                EncounterPolicy.REPLACE_WITH_FALLBACK, barrier);
        assertEquals(EncounterPolicy.REPLACE_WITH_FALLBACK, cr.set().globalMissingPolicy());
        assertEquals(barrier, cr.set().globalMissingFallbackTag());

        CompoundTag chunk = chunk(
                section(0, List.of(id("removedmod:oak_wall"), id("minecraft:dirt")),
                        data(firstNOnZero(120), 2)));
        var out = migrate(chunk, cr);

        assertTrue(out.changed(), "marker mode rewrites the palette");
        assertEquals("minecraft:barrier",
                chunk.getList("sections", Tag.TAG_COMPOUND).getCompound(0)
                        .getCompound("block_states").getList("palette", Tag.TAG_COMPOUND)
                        .getCompound(0).getString("Name"));
        // still recorded, with the original id and its position count
        EncounterReporter enc = cr.set().statistics().encounters();
        EncounterReporter.EncounterRecord rec = enc.record("removedmod:oak_wall");
        assertNotNull(rec);
        assertEquals(MigrationClass.GLOBAL_MISSING, rec.classification());
        assertEquals("REPLACE_WITH_FALLBACK", rec.policy());
        assertEquals(120L, rec.occurrences());
    }

    /** ABORT_CHUNK: the whole chunk is left untouched. */
    @Test
    void abortChunkPolicyLeavesTheWholeChunkUntouched() {
        var cr = compilePackWith(
                """
                {"format_version": 1, "id": "t", "version": 1,
                 "rules": [{"from": "chipped:old_stone", "to": "minecraft:stone"}]}
                """,
                EncounterPolicy.ABORT_CHUNK, null);

        CompoundTag chunk = chunk(
                section(0, List.of(id("chipped:old_stone"), id("removedmod:machine_2")),
                        data(firstNOnZero(10), 2)));
        var out = migrate(chunk, cr);

        assertTrue(out.aborted());
        assertTrue(!out.changed());
        // the migrated id in the same chunk must NOT have been migrated (fail-closed)
        assertEquals("chipped:old_stone",
                chunk.getList("sections", Tag.TAG_COMPOUND).getCompound(0)
                        .getCompound("block_states").getList("palette", Tag.TAG_COMPOUND)
                        .getCompound(0).getString("Name"));
        // abort is tracked; per-id encounter publication for aborted chunks is skipped
        // (pre-existing behavior of the encounter pipeline, unchanged by this feature)
        assertEquals(1L, cr.set().statistics().chunksAborted());
    }

    // ------------------------------------------------------------------
    // JSON report
    // ------------------------------------------------------------------

    @Test
    void jsonReportContainsTheGlobalMissingSection() {
        var cr = compilePack("""
                {"format_version": 1, "id": "t", "version": 1,
                 "rules": [{"from": "chipped:old_stone", "to": "minecraft:stone"}],
                 "legacy_ids": [{"id": "chipped:held_block", "migration_class": "NEEDS_FALLBACK"}]}
                """);
        CompoundTag chunk = chunk(
                section(4, List.of(id("oldfurniture:oak_table"), id("chipped:held_block")),
                        data(firstNOnZero(70), 2)),
                section(5, List.of(id("oldfurniture:oak_table")), null));
        migrate(chunk, cr);

        String json = cr.set().statistics().encounters().renderReport(
                cr.set().statistics(), "1.21.1", "21.1.248", List.of());
        com.google.gson.JsonObject root = EncounterReporter.parseReport(json);

        // top-level summary
        assertEquals(1, root.get("global_missing_ids").getAsInt());
        // section 4: 70 positions; section 5: 4,096 positions
        assertEquals(70L + 4096L, root.get("global_missing_occurrences").getAsLong());
        assertTrue(root.has("global_missing_note"));

        // per-class section (existing structure, new class key)
        com.google.gson.JsonObject byClass = root.getAsJsonObject("encounters").getAsJsonObject("by_class");
        com.google.gson.JsonObject gm = byClass.getAsJsonObject("GLOBAL_MISSING");
        assertNotNull(gm, "GLOBAL_MISSING section must exist");
        assertEquals(1, gm.get("ids").getAsInt());
        assertEquals(70L + 4096L, gm.get("block_occurrences").getAsLong());
        com.google.gson.JsonObject entry = gm.getAsJsonArray("entries").get(0).getAsJsonObject();
        assertEquals("oldfurniture:oak_table", entry.get("id").getAsString());
        assertEquals("GLOBAL_MISSING", entry.get("classification").getAsString());
        assertEquals("REPORT", entry.get("policy").getAsString());
        assertEquals(70L + 4096L, entry.get("occurrences").getAsLong());
        assertFalse(entry.has("migrated"), "GLOBAL_MISSING entries are never migrated");
        assertEquals(1, entry.getAsJsonArray("chunks").size());
        com.google.gson.JsonObject chunkObj = entry.getAsJsonArray("chunks").get(0).getAsJsonObject();
        assertEquals("minecraft:overworld", chunkObj.get("dimension").getAsString());
        assertEquals(21, chunkObj.get("x").getAsInt());
        assertEquals(-8, chunkObj.get("z").getAsInt());
        assertEquals(70L + 4096L, chunkObj.get("occurrences").getAsLong());

        // the known held-back id stays under its own class — not duplicated
        com.google.gson.JsonObject nf = byClass.getAsJsonObject("NEEDS_FALLBACK");
        assertNotNull(nf);
        assertEquals(1, nf.get("ids").getAsInt());
        assertEquals("chipped:held_block", nf.getAsJsonArray("entries").get(0).getAsJsonObject().get("id").getAsString());
        assertEquals(Boolean.FALSE,
                nf.getAsJsonArray("entries").get(0).getAsJsonObject()
                        .getAsJsonObject("metadata").get("currently_registered").getAsBoolean());
        // no cross-listing: the held-back id appears only under NEEDS_FALLBACK
        for (com.google.gson.JsonElement el : gm.getAsJsonArray("entries")) {
            assertEquals("oldfurniture:oak_table", el.getAsJsonObject().get("id").getAsString());
        }
    }
}
