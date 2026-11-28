package com.ashley.blockmigrator.migration.pack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ashley.blockmigrator.migration.pack.MigrationPackSchema.Result;
import org.junit.jupiter.api.Test;

/** Pure Gson-binding tests: no registry access, no bootstrap needed. */
class MigrationPackSchemaTest {

    private static final String VALID = """
            {
              "format_version": 1,
              "id": "test_pack",
              "version": 2,
              "description": "desc",
              "required_mods": ["chipped"],
              "strict": false,
              "policies": {"SAFE_SPOT_CHECK": "REPORT", "*": "REPORT"},
              "fallback_block": "minecraft:barrier",
              "rules": [
                {
                  "from": "chipped:mossy_stone_bricks_49",
                  "to": "chipped:angry_mossy_stone_bricks",
                  "action": "migrate",
                  "migration_class": "SAFE_AUTO",
                  "when": {"facing": "north"},
                  "properties": {
                    "auto_preserve": false,
                    "rename": {"legacy_dir": "facing"},
                    "values": {"facing": {"west": "north"}},
                    "defaults": {"open": "true"},
                    "remove": ["old_bit"]
                  },
                  "metadata": {"confidence": 0.99, "evidence": "lineage", "lineage_target": "chipped:x", "n": 42}
                },
                {
                  "from": "chipped:gone",
                  "action": "removed",
                  "migration_class": "MANUAL_REVIEW"
                },
                {
                  "from": "chipped:unsure",
                  "action": "report",
                  "migration_class": "NEEDS_FALLBACK"
                }
              ],
              "legacy_ids": [
                {"id": "chipped:ambiguous_one", "migration_class": "MANUAL_REVIEW", "metadata": {"why": "3 targets"}}
              ]
            }
            """;

    @Test
    void validPackParses() {
        Result r = MigrationPackSchema.parse("test.json", VALID);
        assertFalse(r.isError());
        MigrationPackSchema.RawPack p = r.pack().pack();
        assertEquals("test_pack", p.id());
        assertEquals(2, p.version());
        assertEquals("desc", p.description());
        assertEquals(java.util.List.of("chipped"), p.requiredMods());
        assertFalse(p.strict());
        assertEquals("REPORT", p.policies().get("SAFE_SPOT_CHECK"));
        assertEquals("minecraft:barrier", p.fallbackBlock());
        assertEquals(3, p.rules().size());

        MigrationPackSchema.RawRule r0 = p.rules().get(0);
        assertEquals(0, r0.index());
        assertEquals("chipped:mossy_stone_bricks_49", r0.from());
        assertEquals("chipped:angry_mossy_stone_bricks", r0.to());
        assertEquals("migrate", r0.action());
        assertEquals("SAFE_AUTO", r0.classification());
        assertEquals(java.util.Map.of("facing", "north"), r0.when());
        MigrationPackSchema.RawProperties props = r0.properties();
        assertEquals(Boolean.FALSE, props.autoPreserve());
        assertEquals(java.util.Map.of("legacy_dir", "facing"), props.rename());
        assertEquals(java.util.Map.of("west", "north"), props.values().get("facing"));
        assertEquals("true", props.defaults().get("open"));
        assertEquals(java.util.List.of("old_bit"), props.remove());
        assertEquals(0.99, ((Number) r0.metadata().get("confidence")).doubleValue(), 1e-9);
        assertEquals("lineage", r0.metadata().get("evidence"));
        assertEquals(42, ((Number) r0.metadata().get("n")).intValue());

        assertEquals("removed", p.rules().get(1).action());
        assertNull(p.rules().get(1).to());
        assertTrue(p.rules().get(1).when().isEmpty());
        assertNull(p.rules().get(1).properties());

        assertEquals("report", p.rules().get(2).action());
        assertEquals(1, p.legacyIds().size());
        assertEquals("chipped:ambiguous_one", p.legacyIds().get(0).id());
        assertEquals("MANUAL_REVIEW", p.legacyIds().get(0).migrationClass());
    }

    @Test
    void defaultsAreStrictAndAutoPreserve() {
        Result r = MigrationPackSchema.parse("t.json", """
                {"format_version": 1, "id": "d", "version": 1,
                 "rules": [{"from": "a:b", "to": "c:d"}]}
                """);
        assertFalse(r.isError());
        assertTrue(r.pack().pack().strict(), "strict defaults to true");
        MigrationPackSchema.RawRule rule = r.pack().pack().rules().get(0);
        assertNull(rule.properties(), "no properties => null");
        assertEquals("migrate", rule.action(), "action defaults to migrate");
        assertNull(rule.classification(), "classification stays null when absent (UNCLASSIFIED applied at compile time)");
    }

    @Test
    void malformedJsonIsAnErrorNotAnException() {
        Result r = MigrationPackSchema.parse("bad.json", "{ not json");
        assertTrue(r.isError());
        assertNotNull(r.error());
        assertTrue(r.error().message().contains("not json") || r.error().message().length() > 0);
    }

    @Test
    void missingOrWrongFormatVersion() {
        assertTrue(MigrationPackSchema.parse("t.json", """
                {"id": "x", "version": 1}
                """).isError());
        assertTrue(MigrationPackSchema.parse("t.json", """
                {"format_version": 2, "id": "x", "version": 1}
                """).isError());
        assertTrue(MigrationPackSchema.parse("t.json", """
                {"format_version": "1", "id": "x", "version": 1}
                """).isError());
    }

    @Test
    void badIdsAndSyntax() {
        assertTrue(MigrationPackSchema.parse("t.json", """
                {"format_version": 1, "id": "Bad Pack", "version": 1}
                """).isError(), "pack id with space");
        assertTrue(MigrationPackSchema.parse("t.json", """
                {"format_version": 1, "id": "ok", "version": 0}
                """).isError(), "version 0");
        assertTrue(MigrationPackSchema.parse("t.json", """
                {"format_version": 1, "id": "ok", "version": 1,
                 "rules": [{"from": "no-namespace", "to": "a:b"}]}
                """).isError(), "from without namespace");
        assertTrue(MigrationPackSchema.parse("t.json", """
                {"format_version": 1, "id": "ok", "version": 1,
                 "rules": [{"from": "a:b", "action": "migrate"}]}
                """).isError(), "migrate without to");
        assertTrue(MigrationPackSchema.parse("t.json", """
                {"format_version": 1, "id": "ok", "version": 1,
                 "rules": [{"from": "a:b", "to": "c:d", "action": "explode"}]}
                """).isError(), "unknown action");
        assertTrue(MigrationPackSchema.parse("t.json", """
                {"format_version": 1, "id": "ok", "version": 1,
                 "rules": [{"from": "a:b", "to": "c:d", "when": {"facing": 3}}]}
                """).isError(), "non-string when value");
        assertTrue(MigrationPackSchema.parse("t.json", """
                {"format_version": 1, "id": "ok", "version": 1,
                 "rules": [{"from": "a:b", "to": "c:d", "when": {"bad name!": "x"}}]}
                """).isError(), "bad property name in when");
    }

    @Test
    void reportActionWithoutToIsFine() {
        Result r = MigrationPackSchema.parse("t.json", """
                {"format_version": 1, "id": "ok", "version": 1,
                 "rules": [{"from": "a:b", "action": "report"}]}
                """);
        assertFalse(r.isError());
        assertNull(r.pack().pack().rules().get(0).to());
    }

    @Test
    void syntaxCheckers() {
        assertTrue(MigrationPackSchema.isResourceLocationSyntax("chipped:angry_mossy_stone_bricks"));
        assertFalse(MigrationPackSchema.isResourceLocationSyntax("chipped:Bad_Name"));
        assertFalse(MigrationPackSchema.isResourceLocationSyntax("no-ns"));
        assertFalse(MigrationPackSchema.isResourceLocationSyntax(""));
        assertTrue(MigrationPackSchema.isValidNamespace("chipped"));
        assertFalse(MigrationPackSchema.isValidNamespace("chipped "));
        assertTrue(MigrationPackSchema.isPropertyNameSyntax("facing"));
        assertFalse(MigrationPackSchema.isPropertyNameSyntax("has space"));
        assertTrue(MigrationPackSchema.isIdSyntax("my_pack_1"));
        assertFalse(MigrationPackSchema.isIdSyntax("My Pack"));
    }
}
