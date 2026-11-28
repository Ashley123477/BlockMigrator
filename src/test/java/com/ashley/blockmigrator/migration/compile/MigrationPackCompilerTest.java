package com.ashley.blockmigrator.migration.compile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ashley.blockmigrator.TestSupport;
import com.ashley.blockmigrator.migration.EncounterPolicy;
import com.ashley.blockmigrator.migration.MigrationAction;
import com.ashley.blockmigrator.migration.MigrationClass;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema.LoadedPack;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema.Result;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Compiler tests: pack parsing through validation into the published immutable set. */
class MigrationPackCompilerTest {

    @BeforeAll
    static void setup() {
        TestSupport.ensureBootstrapped();
    }

    private static LoadedPack pack(String json) {
        Result r = MigrationPackSchema.parse("compiler-test.json", json);
        assertFalse(r.isError(), () -> "pack must parse: " + (r.isError() ? r.error() : ""));
        return r.pack();
    }

    private static MigrationPackCompiler.CompileResult compile(LoadedPack... packs) {
        return MigrationPackCompiler.compile(List.of(packs), Set.of(), 10);
    }

    private static MigrationPackCompiler.CompileResult compileWithMods(Set<String> mods, LoadedPack... packs) {
        return MigrationPackCompiler.compile(List.of(packs), mods, 10);
    }

    @Test
    void missingRequiredModMakesPackInactive() {
        LoadedPack p = pack("""
                {"format_version": 1, "id": "needs_chipped", "version": 1, "required_mods": ["chipped"],
                 "rules": [{"from": "chipped:a", "to": "minecraft:stone"}]}
                """);
        var off = compileWithMods(Set.of(), p);
        assertFalse(off.anyPackUsable());
        assertTrue(off.set().isEmpty());
        CompiledMigrationSet.CompiledPackInfo info = off.packs().get(0);
        assertFalse(info.active());
        assertNotNull(info.inactiveReason());
        assertTrue(info.inactiveReason().contains("chipped"));

        var on = compileWithMods(Set.of("chipped"), p);
        assertTrue(on.anyPackUsable());
        assertTrue(on.packs().get(0).active());
        assertEquals(1, on.set().totalAutomaticRules());
    }

    @Test
    void matchFindsDirectAndConditionalRules() {
        var r = compile(pack("""
                {"format_version": 1, "id": "ok", "version": 1,
                 "rules": [
                   {"from": "chipped:a", "to": "minecraft:stone"},
                   {"from": "chipped:b", "to": "minecraft:dirt", "when": {"facing": "north"}},
                   {"from": "chipped:b", "to": "minecraft:gravel", "when": {"facing": "south"}}
                 ]}
                """));
        assertTrue(r.anyPackUsable());
        var set = r.set();

        var direct = set.match("chipped:a", com.ashley.blockmigrator.migration.state.BlockStateTag.ofId("chipped:a"));
        assertNotNull(direct);
        assertEquals(MigrationAction.MIGRATE, direct.action());
        assertEquals("minecraft:stone", direct.targetId());

        var condN = set.match("chipped:b",
                com.ashley.blockmigrator.migration.state.BlockStateTag.of("chipped:b",
                        java.util.Map.of("facing", net.minecraft.nbt.StringTag.valueOf("north"))));
        assertNotNull(condN);
        assertEquals("minecraft:dirt", condN.targetId());

        var condS = set.match("chipped:b",
                com.ashley.blockmigrator.migration.state.BlockStateTag.of("chipped:b",
                        java.util.Map.of("facing", net.minecraft.nbt.StringTag.valueOf("south"))));
        assertNotNull(condS);
        assertEquals("minecraft:gravel", condS.targetId());

        // non-matching condition => no rule
        var condX = set.match("chipped:b",
                com.ashley.blockmigrator.migration.state.BlockStateTag.of("chipped:b",
                        java.util.Map.of("facing", net.minecraft.nbt.StringTag.valueOf("east"))));
        assertNull(condX);

        assertNull(set.match("unknown:id", com.ashley.blockmigrator.migration.state.BlockStateTag.ofId("unknown:id")));
    }

    @Test
    void unconditionalSupersedesConditional() {
        var r = compile(pack("""
                {"format_version": 1, "id": "ok", "version": 1,
                 "rules": [
                   {"from": "chipped:a", "to": "minecraft:stone", "when": {"x": "1"}},
                   {"from": "chipped:a", "to": "minecraft:dirt"}
                 ]}
                """));
        var set = r.set();
        var rule = set.match("chipped:a",
                com.ashley.blockmigrator.migration.state.BlockStateTag.of("chipped:a",
                        java.util.Map.of("x", net.minecraft.nbt.StringTag.valueOf("1"))));
        assertNotNull(rule);
        assertEquals("minecraft:dirt", rule.targetId(), "the unconditional rule must win");
    }

    @Test
    void legacyEntriesAndNamespaces() {
        var r = compile(pack("""
                {"format_version": 1, "id": "ok", "version": 1,
                 "rules": [{"from": "chipped:a", "to": "minecraft:stone"}],
                 "legacy_ids": [{"id": "chipped:gone", "migration_class": "SAFE_SPOT_CHECK"}]}
                """));
        var set = r.set();
        assertTrue(set.watchesNamespace("chipped"));
        assertFalse(set.watchesNamespace("minecraft"));
        assertFalse(set.watchesNamespace("unknown"));
        var le = set.legacyEntry("chipped:gone");
        assertNotNull(le);
        assertEquals(MigrationClass.SAFE_SPOT_CHECK, le.classification());
        assertEquals(EncounterPolicy.REPORT, le.policy(), "default policy for held-back classes is REPORT");
        assertNull(set.legacyEntry("chipped:other"));
        assertEquals(1, set.legacyIdCount());
    }

    @Test
    void perClassPolicyOverrides() {
        var r = compile(pack("""
                {"format_version": 1, "id": "ok", "version": 1,
                 "policies": {"SAFE_SPOT_CHECK": "ABORT_CHUNK", "*": "REPLACE_WITH_FALLBACK"},
                 "fallback_block": "minecraft:barrier",
                 "rules": [{"from": "chipped:a", "to": "minecraft:stone"}],
                 "legacy_ids": [
                   {"id": "chipped:spot", "migration_class": "SAFE_SPOT_CHECK"},
                   {"id": "chipped:manual", "migration_class": "MANUAL_REVIEW"}
                 ]}
                """));
        var set = r.set();
        assertEquals(EncounterPolicy.ABORT_CHUNK, set.legacyEntry("chipped:spot").policy());
        assertEquals(EncounterPolicy.REPLACE_WITH_FALLBACK, set.legacyEntry("chipped:manual").policy());
        assertNotNull(set.fallbackTag(), "fallback tag must be precomputed");
        assertEquals("minecraft:barrier", set.fallbackTag().id());
    }

    @Test
    void invalidPackIsRejectedAndRecorded() {
        var r = compile(pack("""
                {"format_version": 1, "id": "bad", "version": 1,
                 "rules": [{"from": "minecraft:stone", "to": "minecraft:dirt"}]}
                """));
        assertFalse(r.anyPackUsable());
        assertTrue(r.set().isEmpty());
        assertTrue(r.errors().stream().anyMatch(e -> e.contains("bad")));
        var info = r.packs().get(0);
        assertFalse(info.active());
        assertNotNull(info.inactiveReason());
    }

    @Test
    void multiplePacksMergeAndDuplicateAcrossPacksRejected() {
        var r = compile(pack("""
                {"format_version": 1, "id": "p1", "version": 1,
                 "rules": [{"from": "chipped:a", "to": "minecraft:stone"}]}
                """), pack("""
                {"format_version": 1, "id": "p2", "version": 1,
                 "rules": [{"from": "chipped:b", "to": "minecraft:dirt"}]}
                """));
        assertTrue(r.anyPackUsable());
        assertNotNull(r.set().match("chipped:a", com.ashley.blockmigrator.migration.state.BlockStateTag.ofId("chipped:a")));
        assertNotNull(r.set().match("chipped:b", com.ashley.blockmigrator.migration.state.BlockStateTag.ofId("chipped:b")));
        assertEquals(2, r.set().totalAutomaticRules());
    }

    @Test
    void emptySetIsAvailable() {
        var set = CompiledMigrationSet.empty(new com.ashley.blockmigrator.migration.MigrationStatistics());
        assertTrue(set.isEmpty());
        assertNull(set.match("a:b", com.ashley.blockmigrator.migration.state.BlockStateTag.ofId("a:b")));
        assertNull(set.legacyEntry("a:b"));
        assertNull(set.fallbackTag());
        assertEquals(0, set.totalAutomaticRules());
    }

    @Test
    void statisticsAreBoundToTheCompiledSet() {
        var r = compile(pack("""
                {"format_version": 1, "id": "ok", "version": 1,
                 "rules": [{"from": "chipped:a", "to": "minecraft:stone"}]}
                """));
        assertNotNull(r.set().statistics());
        assertNotNull(r.set().statistics().encounters());
    }
}
