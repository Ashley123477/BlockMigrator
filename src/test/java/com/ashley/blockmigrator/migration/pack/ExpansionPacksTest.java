package com.ashley.blockmigrator.migration.pack;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExpansionPacksTest {
    @Test void seededCreateDecoTypoIsRepairedWithoutChangingOtherOverrides() throws Exception {
        try (var in = getClass().getResourceAsStream("/migrations/createdeco_1_18_to_1_21.json")) {
            String fixed = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            String old = fixed.replace("\"version\": 2", "\"version\": 1")
                    .replace("\"to\": \"minecraft:iron_bars\"", "\"to\": \"minecraft:iron_bars_overlay\"");
            var loaded = MigrationPackSchema.parse("external", old).pack();
            var repaired = MigrationPackLoader.repairKnownCreateDecoTypo(loaded);
            var overlay = repaired.pack().rules().stream()
                    .filter(r -> r.from().equals("createdeco:polished_iron_bars_overlay")).findFirst().orElseThrow();
            assertEquals("minecraft:iron_bars", overlay.to());
            var custom = MigrationPackSchema.parse("external", fixed.replace("minecraft:iron_bars", "minecraft:glass")).pack();
            assertSame(custom, MigrationPackLoader.repairKnownCreateDecoTypo(custom));
        }
    }

    @Test void allVanillaExpansionTargetsExistInTheActualRegistry() throws Exception {
        com.ashley.blockmigrator.TestSupport.ensureBootstrapped();
        for (String resource : MigrationPackLoader.listBundledResources()) {
            try (var in = getClass().getResourceAsStream("/" + resource)) {
                var result = MigrationPackSchema.parse(new InputStreamReader(in, StandardCharsets.UTF_8), resource);
                assertFalse(result.isError());
                for (var rule : result.pack().pack().rules()) {
                    if (rule.to() != null && rule.to().startsWith("minecraft:")) {
                        assertTrue(net.minecraft.core.registries.BuiltInRegistries.BLOCK.containsKey(
                                net.minecraft.resources.ResourceLocation.parse(rule.to())), rule.to());
                    }
                }
            }
        }
    }

    @Test void resourcePathsAllowSlashesButNamespacesDoNot() {
        assertTrue(MigrationPackSchema.isResourceLocationSyntax("fantasyfurniture:bone/skeleton/chest"));
        assertFalse(MigrationPackSchema.isResourceLocationSyntax("fantasy/furniture:chest"));
        assertFalse(MigrationPackSchema.isResourceLocationSyntax("fantasyfurniture:chest:other"));
        assertFalse(MigrationPackSchema.isValidNamespace("fantasy/furniture"));
    }

    @Test void fantasyPackCoversEveryRenamedBlockAndMarksRemovedAlternatives() throws Exception {
        try (var in = getClass().getResourceAsStream("/migrations/fantasyfurniture_1_18_to_1_21.json")) {
            assertNotNull(in);
            var result = MigrationPackSchema.parse(new InputStreamReader(in, StandardCharsets.UTF_8), "fantasy");
            assertFalse(result.isError(), () -> String.valueOf(result.error()));
            var rules = result.pack().pack().rules();
            // 1.0.57 split five chairs/lights into conditional rules (base cell, upper cell -> air/water).
            assertEquals(303, rules.size());
            assertEquals(293, rules.stream().map(r -> r.from()).distinct().count());
            assertFalse(rules.stream().anyMatch(r -> r.from().equals("fantasyfurniture:furniture_station")));
            assertTrue(rules.stream().anyMatch(r -> r.from().equals("fantasyfurniture:royal/bed_double")
                    && r.to().equals("fantasyfurniture_royal:bed_double")));
            assertTrue(rules.stream().anyMatch(r -> r.from().equals("fantasyfurniture:decorations/royal_crown")
                    && r.to().equals("fantasyfurniture_royal:crown")));
            assertTrue(rules.stream().anyMatch(r -> r.from().equals("fantasyfurniture:nordic/table_large")
                    // Fantasy Furniture 10.3 (live server) restored the large/small/wide Nordic tables.
                    && r.to().equals("fantasyfurniture_nordic:table_large")));
        }
    }

    @Test void allExpansionPacksParseAndHaveUniqueSourcesAndExpectedCoverage() throws Exception {
        var ids = new HashSet<String>();
        int count = 0;
        for (String pack : List.of("moa_art_1_18_to_1_21", "moa_bath_1_18_to_1_21",
                "moa_cookery_1_18_to_1_21", "moa_science_1_18_to_1_21", "moa_toys_1_18_to_1_21",
                "engineersdecor_1_18_to_reforged", "engineersdecor_removed_alternatives", "neoncraft2_to_neoncraft",
                "createdeco_1_18_to_1_21", "createdeco_removed_alternatives",
                "tconstruct_clear_glass_to_connectedglass", "chipped_rough_cobblestone_recovery")) {
            try (var in = getClass().getResourceAsStream("/migrations/" + pack + ".json")) {
                assertNotNull(in, pack);
                var result = MigrationPackSchema.parse(new InputStreamReader(in, StandardCharsets.UTF_8), pack);
                assertFalse(result.isError(), () -> String.valueOf(result.error()));
                for (var rule : result.pack().pack().rules()) {
                    assertTrue(ids.add(rule.from()), "Duplicate source: " + rule.from());
                    assertNotEquals(rule.from(), rule.to());
                    count++;
                }
            }
        }
        // Three flat catwalk aliases now belong to the conditional city_legacy_catwalks pack.
        assertEquals(1729, count);
        for (String id : List.of("createdeco:worn_bricks", "createdeco:cast_iron_bars", "tconstruct:clear_glass",
                "chipped:cobblestone_7", "neoncraft2:wallneon_letter_a_white", "moa_decor_art:aerosolamarillo")) {
            assertTrue(ids.contains(id), id);
        }
    }
}
