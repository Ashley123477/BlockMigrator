package com.ashley.blockmigrator.migration.compile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ashley.blockmigrator.TestSupport;
import com.ashley.blockmigrator.migration.MigrationClass;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema.LoadedPack;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema.Result;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Validator tests against the live registry. Requires bootstrap. */
class MigrationValidatorTest {
    @Test void stateOnlyRewriteMustRemoveAnObsoletePredicateAndRequireExplicitApproval() {
        String json="""
            {"format_version":1,"id":"legacy_state","version":1,
             "rules":[{"from":"minecraft:oak_stairs","to":"minecraft:oak_stairs",
              "when":{"legacy_direction":"north"},"metadata":{"allow_existing_source":true},
              "properties":{"auto_preserve":true,"remove":["legacy_direction"]}}]}
            """;
        assertTrue(validate(json,Set.of()).valid());
        assertFalse(validate(json.replace("\"remove\":[\"legacy_direction\"]","\"remove\":[]"),Set.of()).valid());
        assertFalse(validate(json.replace("legacy_direction","facing"),Set.of()).valid());
        assertFalse(validate(json.replace("\"allow_existing_source\":true","\"allow_existing_source\":false"),Set.of()).valid());
    }
    @Test void contentRevisionTwoDoesNotChangeTheSchemaVersion() {
        var result=validate("""
            {"format_version":1,"id":"revision_two","version":2,
             "rules":[{"from":"oldmod:sulfur","to":"minecraft:stone"}]}
            """,Set.of());
        assertTrue(result.valid(),result.errors().toString());
    }
    @Test void registeredSourceRequiresAnExplicitBooleanApprovalAndStillValidatesTarget() {
        String json="""
            {"format_version":1,"id":"approved_alias","version":1,
             "rules":[{"from":"minecraft:dirt","to":"minecraft:stone",
               "metadata":{"allow_existing_source":%s}}]}
            """;
        assertTrue(validate(json.formatted("true"),Set.of()).valid());
        assertFalse(validate(json.formatted("false"),Set.of()).valid());
        assertFalse(validate(json.formatted("\"true\""),Set.of()).valid());
        assertFalse(validate(json.formatted("true").replace("minecraft:stone","missingmod:stone"),Set.of()).valid());
        assertFalse(validate(json.formatted("true").replace("minecraft:stone","minecraft:dirt"),Set.of()).valid());
    }

    @BeforeAll
    static void setup() {
        TestSupport.ensureBootstrapped();
    }

    private static LoadedPack pack(String json) {
        Result r = MigrationPackSchema.parse("validator-test.json", json);
        assertFalse(r.isError(), "pack must parse: " + (r.isError() ? r.error() : ""));
        return r.pack();
    }

    private static MigrationValidator.PackValidation validate(String json, Set<String> mods) {
        return MigrationValidator.validate(pack(json), mods);
    }

    private static final String RULES = "\"rules\": [";

    @Test
    void minimalValidPack() {
        var v = validate("""
                {"format_version": 1, "id": "ok", "version": 1,
                 "rules": [{"from": "chipped:mossy_stone_bricks_49", "to": "minecraft:stone", "migration_class": "SAFE_AUTO"}]}
                """, Set.of());
        assertTrue(v.valid(), () -> "errors=" + v.errors() + " warnings=" + v.warnings());
        assertEquals(1, v.automaticRuleCount());
        assertTrue(v.heldBackCounts().isEmpty());
    }

    @Test
    void modernBlockAsSourceIsRejected() {
        var v = validate("""
                {"format_version": 1, "id": "ok", "version": 1,
                 "rules": [{"from": "minecraft:stone", "to": "minecraft:dirt"}]}
                """, Set.of());
        assertFalse(v.valid());
        assertTrue(v.errors().stream().anyMatch(e -> e.contains("exists in the current registry")));
    }

    @Test
    void nonexistentTargetIsRejected() {
        var v = validate("""
                {"format_version": 1, "id": "ok", "version": 1,
                 "rules": [{"from": "chipped:x", "to": "minecraft:definitely_not_a_block"}]}
                """, Set.of());
        assertFalse(v.valid());
        assertTrue(v.errors().stream().anyMatch(e -> e.contains("does not exist in the registry")));
    }

    @Test
    void badPropertySpecsAreRejected() {
        // rename to a property the target does not have
        var v1 = validate("""
                {"format_version": 1, "id": "ok", "version": 1,
                 "rules": [{"from": "chipped:x", "to": "minecraft:oak_door",
                            "properties": {"rename": {"a": "no_such_prop"}}}]}
                """, Set.of());
        assertFalse(v1.valid());
        assertTrue(v1.errors().stream().anyMatch(e -> e.contains("does not exist on target")));

        // value map to a value the property does not accept
        var v2 = validate("""
                {"format_version": 1, "id": "ok", "version": 1,
                 "rules": [{"from": "chipped:x", "to": "minecraft:oak_door",
                            "properties": {"values": {"facing": {"west": "nowhere"}}}}]}
                """, Set.of());
        assertFalse(v2.valid());
        assertTrue(v2.errors().stream().anyMatch(e -> e.contains("does not accept")));

        // default to a missing property
        var v3 = validate("""
                {"format_version": 1, "id": "ok", "version": 1,
                 "rules": [{"from": "chipped:x", "to": "minecraft:stone",
                            "properties": {"defaults": {"facing": "north"}}}]}
                """, Set.of());
        assertFalse(v3.valid());

        // property rename to itself
        var v4 = validate("""
                {"format_version": 1, "id": "ok", "version": 1,
                 "rules": [{"from": "chipped:x", "to": "minecraft:oak_door",
                            "properties": {"rename": {"facing": "facing"}}}]}
                """, Set.of());
        assertFalse(v4.valid());
        assertTrue(v4.errors().stream().anyMatch(e -> e.contains("renames to itself")));
    }

    @Test
    void legalPropertySpecsPass() {
        var v = validate("""
                {"format_version": 1, "id": "ok", "version": 1,
                 "rules": [{"from": "chipped:x", "to": "minecraft:oak_door",
                            "properties": {
                              "auto_preserve": true,
                              "rename": {"legacy_dir": "facing"},
                              "values": {"half": {"upper": "lower"}},
                              "defaults": {"open": "true"},
                              "remove": ["ancient"]
                            }}]}
                """, Set.of());
        assertTrue(v.valid(), () -> "errors=" + v.errors() + " warnings=" + v.warnings());
    }

    @Test
    void duplicateFromAndWhenIsRejected() {
        var v = validate("""
                {"format_version": 1, "id": "ok", "version": 1,
                 "rules": [
                   {"from": "chipped:x", "to": "minecraft:stone", "when": {"a": "1"}},
                   {"from": "chipped:x", "to": "minecraft:dirt", "when": {"a": "1"}}
                 ]}
                """, Set.of());
        assertFalse(v.valid());
        assertTrue(v.errors().stream().anyMatch(e -> e.contains("duplicate rule")));
        // different 'when' is allowed
        var v2 = validate("""
                {"format_version": 1, "id": "ok", "version": 1,
                 "rules": [
                   {"from": "chipped:x", "to": "minecraft:stone", "when": {"a": "1"}},
                   {"from": "chipped:x", "to": "minecraft:dirt", "when": {"a": "2"}}
                 ]}
                """, Set.of());
        assertTrue(v2.valid(), () -> "errors=" + v2.errors());
    }

    @Test
    void removedAndReportRules() {
        var v = validate("""
                {"format_version": 1, "id": "ok", "version": 1,
                 "rules": [
                   {"from": "chipped:gone", "action": "removed", "migration_class": "MANUAL_REVIEW"},
                   {"from": "chipped:unsure", "action": "report", "migration_class": "NEEDS_FALLBACK"}
                 ]}
                """, Set.of());
        assertTrue(v.valid(), () -> "errors=" + v.errors());
        assertEquals(0, v.automaticRuleCount());
        assertEquals(1, v.heldBackCounts().get(MigrationClass.MANUAL_REVIEW));
        assertEquals(1, v.heldBackCounts().get(MigrationClass.NEEDS_FALLBACK));

        // REMOVED must not define a 'to'
        var v2 = validate("""
                {"format_version": 1, "id": "ok", "version": 1,
                 "rules": [{"from": "chipped:gone", "action": "removed", "to": "minecraft:stone"}]}
                """, Set.of());
        assertFalse(v2.valid());
    }

    @Test
    void legacyIdsChecked() {
        var v = validate("""
                {"format_version": 1, "id": "ok", "version": 1,
                 "legacy_ids": [
                   {"id": "chipped:gone1", "migration_class": "MANUAL_REVIEW"},
                   {"id": "chipped:gone1", "migration_class": "MANUAL_REVIEW"},
                   {"id": "minecraft:stone", "migration_class": "MANUAL_REVIEW"},
                   {"id": "chipped:gone2"}
                 ]}
                """, Set.of());
        assertFalse(v.valid());
        assertTrue(v.errors().stream().anyMatch(e -> e.contains("duplicate legacy_id")));
        assertTrue(v.errors().stream().anyMatch(e -> e.contains("modern block")));
        assertTrue(v.errors().stream().anyMatch(e -> e.contains("migration_class")));
        assertEquals(1, v.heldBackCounts().get(MigrationClass.MANUAL_REVIEW));
    }

    @Test
    void missingRequiredModsAreReportedNotErrors() {
        var v = validate("""
                {"format_version": 1, "id": "ok", "version": 1, "required_mods": ["chipped", "other"]}
                """, Set.of("chipped"));
        assertTrue(v.valid());
        assertEquals(java.util.List.of("other"), v.missingMods());
    }

    @Test
    void strictEscalatesWarnings() {
        // properties on a report rule are ignored -> warning
        String json = """
                {"format_version": 1, "id": "ok", "version": 1, "strict": %s,
                 "rules": [{"from": "chipped:x", "action": "report",
                            "properties": {"defaults": {"a": "1"}}}]}
                """;
        var strict = validate(json.formatted("true"), Set.of());
        assertFalse(strict.valid());
        assertFalse(strict.warnings().isEmpty());
        var loose = validate(json.formatted("false"), Set.of());
        assertTrue(loose.valid());
    }

    @Test
    void selfLoopIsRejectedStructurally() {
        // from == to can only pass both checks if the block is both absent and present in the
        // registry — impossible; the from-is-modern check fires first.
        var v = validate("""
                {"format_version": 1, "id": "ok", "version": 1,
                 "rules": [{"from": "minecraft:stone", "to": "minecraft:stone"}]}
                """, Set.of());
        assertFalse(v.valid());
    }

    @Test
    void runtimeAssignedClassesCannotBeDeclaredInPacks() {
        // GLOBAL_MISSING is assigned by the runtime (ids absent from the current registry);
        // a pack declaring it would corrupt the global-missing statistics, so it is rejected
        // on both the legacy_ids and rule paths.
        var legacy = validate("""
                {"format_version": 1, "id": "ok", "version": 1,
                 "legacy_ids": [{"id": "chipped:x", "migration_class": "GLOBAL_MISSING"}]}
                """, Set.of());
        assertFalse(legacy.valid());
        assertTrue(legacy.errors().stream().anyMatch(e -> e.contains("GLOBAL_MISSING")));

        var rule = validate("""
                {"format_version": 1, "id": "ok", "version": 1,
                 "rules": [{"from": "chipped:x", "action": "report",
                             "migration_class": "GLOBAL_MISSING"}]}
                """, Set.of());
        assertFalse(rule.valid());
        assertTrue(rule.errors().stream().anyMatch(e -> e.contains("GLOBAL_MISSING")));
    }
}
