package com.ashley.blockmigrator.migration.pack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ashley.blockmigrator.migration.pack.MigrationPackSchema.Result;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests the bundled-resource discovery paths of {@link MigrationPackLoader}:
 *
 * <ul>
 *   <li>jar-entry enumeration (the production path — NeoForge's classloader does not list
 *       mod-jar directories, so packs are enumerated directly from the mod's own jar), and
 *   <li>classpath listing/opening (the dev path — a resource directory on the classpath).
 * </ul>
 */
class MigrationPackLoaderTest {
    @Test void oldSeededEconomyDefinitionsUpgradeButCustomMappingsStayUntouched() throws Exception {
        for (String id : List.of("calemieconomy_trading_posts", "city_coin_stacks", "economy_infrastructure", "remaining_recovery_1_0_5_ceconomynextgen")) {
            try (var input = MigrationPackLoader.openBundledResource("migrations/" + id + ".json")) {
                String modern = new String(input.readAllBytes(), StandardCharsets.UTF_8);
                String legacy = modern.replace("\"ceconomy\"", "\"ceconomynextgen\"").replace("ceconomy:", "ceconomynextgen:");
                var old = MigrationPackSchema.parse("external", legacy).pack();
                var fixed = MigrationPackLoader.repairKnownEconomyRename(old);
                assertEquals(List.of("ceconomy"), fixed.pack().requiredMods());
                assertEquals(MigrationPackSchema.parse("modern",modern).pack().pack().rules(),fixed.pack().rules());
                assertEquals(fixed,MigrationPackLoader.repairKnownEconomyRename(fixed));
                var custom = MigrationPackSchema.parse("custom", legacy.replace("ceconomynextgen:", "custom:")).pack();
                assertEquals(custom,MigrationPackLoader.repairKnownEconomyRename(custom));
            }
        }
    }
    @Test void coexistenceIsPermittedOnlyForApprovedPlotTargets() throws Exception {
        try (var input = MigrationPackLoader.openBundledResource("migrations/calemicrime_plots_to_cplots.json")) {
            String json = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            var old = MigrationPackSchema.parse("external",json).pack();
            var fixed = MigrationPackLoader.repairKnownPlotSources(old);
            assertTrue(fixed.pack().rules().stream().allMatch(r -> Boolean.TRUE.equals(r.metadata().get("allow_existing_source"))));
            assertEquals(fixed,MigrationPackLoader.repairKnownPlotSources(fixed));
            var custom = MigrationPackSchema.parse("custom",json.replace("cplots:mine_generator","minecraft:stone")).pack();
            assertEquals(custom,MigrationPackLoader.repairKnownPlotSources(custom));
        }
    }
    @Test void seededSulfurRulesUpgradeOnlyExactShippedTargetsAndAreIdempotent() {
        String json="""
            {"format_version":1,"id":"remaining_recovery_1_0_5_nifty","version":1,"required_mods":["nifty"],
             "rules":[{"from":"thermal:sulfur_ore","to":"nifty:sulfur_ore"},
                      {"from":"thermal:deepslate_sulfur_ore","to":"nifty:sulfur_ore"}]}
            """;
        var old=MigrationPackSchema.parse("seeded",json).pack();
        var fixed=MigrationPackLoader.repairKnownSulfurTargets(old);
        assertEquals(List.of("crimeadditions"),fixed.pack().requiredMods());
        assertEquals("crimeadditions:sulfur_ore",fixed.pack().rules().get(0).to());
        assertEquals("crimeadditions:deepslate_sulfur_ore",fixed.pack().rules().get(1).to());
        assertEquals(fixed,MigrationPackLoader.repairKnownSulfurTargets(fixed));
        var custom=MigrationPackSchema.parse("custom",json.replace("nifty:sulfur_ore","minecraft:stone")).pack();
        assertEquals(custom,MigrationPackLoader.repairKnownSulfurTargets(custom));
    }

    /** Builds a jar with a realistic mix of entries and checks only top-level {@code migrations/*.json} survive. */
    @Test
    void jarEnumerationKeepsOnlyTopLevelBundledPacks(@TempDir Path dir) throws Exception {
        Path jarPath = dir.resolve("fake-mod.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jarPath))) {
            out.putNextEntry(new JarEntry("META-INF/MANIFEST.MF"));
            out.write("Manifest-Version: 1.0\n".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();

            out.putNextEntry(new JarEntry("migrations/real_pack.json"));
            out.write("{\"format_version\":1,\"id\":\"real_pack\",\"version\":1}".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();

            // Must be excluded: nested, non-json, and outside the bundled dir.
            out.putNextEntry(new JarEntry("migrations/sub/nested.json"));
            out.write("{}".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
            out.putNextEntry(new JarEntry("migrations/readme.txt"));
            out.write("hi".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
            out.putNextEntry(new JarEntry("unrelated/other.json"));
            out.write("{}".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }

        Set<String> seen = new LinkedHashSet<>();
        List<String> out = new ArrayList<>();
        MigrationPackLoader.appendJarEntries(jarPath, seen, out);

        assertEquals(List.of("migrations/real_pack.json"), out,
                "only top-level migrations/*.json entries may be reported");
        assertTrue(seen.contains("migrations/real_pack.json"));
        assertFalse(seen.contains("migrations/sub/nested.json"));
        assertFalse(seen.contains("migrations/readme.txt"));
        assertFalse(seen.contains("unrelated/other.json"));
    }

    /** A second scan of the same jar must not duplicate entries (dedupe by resource path). */
    @Test
    void jarEnumerationDedupesOnSecondScan(@TempDir Path dir) throws Exception {
        Path jarPath = dir.resolve("mod.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jarPath))) {
            out.putNextEntry(new JarEntry("migrations/a.json"));
            out.write("{}".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }

        Set<String> seen = new LinkedHashSet<>();
        List<String> out = new ArrayList<>();
        MigrationPackLoader.appendJarEntries(jarPath, seen, out);
        MigrationPackLoader.appendJarEntries(jarPath, seen, out);
        assertEquals(List.of("migrations/a.json"), out, "re-scan must not add duplicates");
    }

    /** In a plain classpath (dev/test) the bundled Chipped pack is listed and openable by name. */
    @Test
    void classpathListsAndOpensBundledChippedPack() throws Exception {
        List<String> listed = MigrationPackLoader.listBundledResources();
        assertTrue(listed.contains("migrations/chipped_1_18_2_to_1_21_1.json"),
                "bundled Chipped pack must be discoverable on the classpath; got: " + listed);

        try (InputStream in = MigrationPackLoader.openBundledResource("migrations/chipped_1_18_2_to_1_21_1.json")) {
            assertNotNull(in, "openBundledResource must return a stream for the bundled pack");
            String json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            Result r = MigrationPackSchema.parse("classpath:chipped", json);
            assertFalse(r.isError(), "opened bundled pack must parse: " + r.error());
            assertEquals("chipped_1_18_2_to_1_21_1", r.pack().pack().id());
        }
    }

    /** A missing resource yields null (not an exception) so callers can report a clean parse error. */
    @Test
    void openBundledResourceReturnsNullWhenMissing() throws Exception {
        try (InputStream in = MigrationPackLoader.openBundledResource("migrations/definitely_not_here.json")) {
            assertEquals(null, in);
        }
    }
}
