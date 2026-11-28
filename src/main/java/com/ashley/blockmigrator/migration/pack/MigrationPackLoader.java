package com.ashley.blockmigrator.migration.pack;

import com.ashley.blockmigrator.BlockMigrator;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema.LoadedPack;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema.ParseError;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema.Result;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforgespi.language.IModFileInfo;
import org.slf4j.Logger;

/**
 * Discovers and parses migration packs from:
 *
 * <ol>
 *   <li>the external directory {@code <config>/<modid>/migrations/} (wins over bundled
 *       packs with the same pack id; five approved byte-exact obsolete overrides use their updated rules), and
 *   <li>bundled resources inside the mod jar under {@code migrations/}.
 * </ol>
 *
 * <p>Loading is pure file/resource IO plus JSON parsing: no registry access happens here, so it
 * is safe to run before the game registries are final (the validator/compiler do the registry
 * work later).
 */
public final class MigrationPackLoader {
    private static final Logger LOGGER = BlockMigrator.LOGGER;

    private MigrationPackLoader() {}

    /** External pack directory: {@code <config>/blockmigrator/migrations}. */
    public static Path externalDir() {
        return FMLPaths.CONFIGDIR.get().resolve("blockmigrator").resolve("migrations");
    }

    /**
     * Scans both sources and parses every {@code *.json} pack file.
     *
     * @return parsed packs (external first) plus parse errors; never throws
     */
    public static MigrationPackSchema.ScanResult scan() {
        List<LoadedPack> packs = new ArrayList<>();
        List<ParseError> errors = new ArrayList<>();

        // 1) external directory
        Path dir = externalDir();
        if (Files.isDirectory(dir)) {
            try (Stream<Path> files = Files.list(dir)) {
                List<Path> jsonFiles = files
                        .filter(p -> p.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".json"))
                        .sorted()
                        .toList();
                for (Path p : jsonFiles) {
                    parseFile(p, packs, errors);
                }
            } catch (IOException e) {
                errors.add(new ParseError(dir.toString(), "failed to list directory: " + e.getMessage()));
            }
        }

        // 2) bundled resources in the mod jar (or dev resource directory)
        for (String resourcePath : listBundledResources()) {
            String packSource = "bundled:" + resourcePath;
            InputStream in = openBundledResource(resourcePath);
            if (in == null) {
                errors.add(new ParseError(packSource, "resource listed but not readable"));
                continue;
            }
            try (in) {
                parseStream(in, packSource, packs, errors);
            } catch (IOException e) {
                errors.add(new ParseError(packSource, "failed to read bundled resource: " + e.getMessage()));
            }
        }

        return new MigrationPackSchema.ScanResult(packs, errors);
    }

    private static void parseFile(Path p, List<LoadedPack> out, List<ParseError> errors) {
        String source = p.toString();
        try {
            byte[] contents = Files.readAllBytes(p);
            var replacement = KnownOverrideUpdates.resolve(p, contents);
            String json = replacement == null ? new String(contents, StandardCharsets.UTF_8) : replacement.json();
            if (replacement != null) source = replacement.source();
            Result r = MigrationPackSchema.parse(source, json);
            if (r.isError()) {
                errors.add(r.error());
            } else {
                out.add(r.pack());
            }
        } catch (IOException e) {
            errors.add(new ParseError(source, "failed to read file: " + e.getMessage()));
        }
    }

    private static void parseStream(InputStream in, String source, List<LoadedPack> out, List<ParseError> errors) {
        try (var reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            Result r = MigrationPackSchema.parse(reader, source);
            if (r.isError()) {
                errors.add(r.error());
            } else {
                out.add(r.pack());
            }
        } catch (IOException e) {
            errors.add(new ParseError(source, "failed to parse stream: " + e.getMessage()));
        }
    }

    /**
     * Resolves this mod's own file on disk: the mod jar in production, or the resource
     * directory in dev. {@code null} when unavailable (unit tests, very early lifecycle).
     *
     * <p>Why this is needed: NeoForge's production classloader resolves individual resources
     * inside a mod jar, but it does <em>not</em> expose directory listings of the mod jar
     * through {@code ClassLoader.getResources("migrations")} — so bundled packs must be
     * enumerated from the mod file itself.
     */
    private static Path bundledModFile() {
        try {
            IModFileInfo info = ModList.get().getModFileById(BlockMigrator.MODID);
            if (info == null) {
                return null;
            }
            return info.getFile().getFilePath();
        } catch (Throwable t) {
            // ModList is not available in plain unit-test JVMs; the classpath scan still works.
            return null;
        }
    }

    /**
     * Lists bundled {@code migrations/*.json} resources. Works from a directory classpath (dev)
     * and from a jar (production): classloader enumeration plus a direct scan of this mod's own
     * file, deduplicated by resource path.
     */
    static List<String> listBundledResources() {
        List<String> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        try {
            Enumeration<java.net.URL> urls = MigrationPackLoader.class.getClassLoader().getResources(MigrationPackSchema.BUNDLED_DIR);
            while (urls.hasMoreElements()) {
                java.net.URL url = urls.nextElement();
                String protocol = url.getProtocol();
                if (protocol.equals("file")) {
                    Path dir = Path.of(url.toURI());
                    if (Files.isDirectory(dir)) {
                        try (Stream<Path> files = Files.list(dir)) {
                            for (Path p : files
                                    .filter(f -> f.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".json"))
                                    .sorted()
                                    .toList()) {
                                String name = MigrationPackSchema.BUNDLED_DIR + "/" + p.getFileName();
                                if (seen.add(name)) {
                                    out.add(name);
                                }
                            }
                        }
                    }
                } else if (protocol.equals("jar")) {
                    String spec = url.getPath(); // file:/path/to.jar!/migrations
                    int bang = spec.indexOf("!/");
                    if (bang < 0) {
                        continue;
                    }
                    Path jarPath = Path.of(java.net.URI.create(spec.substring(0, bang)));
                    if (!Files.isRegularFile(jarPath)) {
                        continue;
                    }
                    appendJarEntries(jarPath, seen, out);
                }
            }
        } catch (Exception e) {
            LOGGER.warn("Failed while listing bundled migration packs from the classpath: {}", e.getMessage());
        }

        // Production path: enumerate this mod's own file directly (the classloader above does
        // not list mod-jar directories in a production server).
        Path modFile = bundledModFile();
        if (modFile != null) {
            try {
                if (Files.isRegularFile(modFile)
                        && modFile.toString().toLowerCase(java.util.Locale.ROOT).endsWith(".jar")) {
                    appendJarEntries(modFile, seen, out);
                } else if (Files.isDirectory(modFile)) {
                    Path dir = modFile.resolve(MigrationPackSchema.BUNDLED_DIR);
                    if (Files.isDirectory(dir)) {
                        try (Stream<Path> files = Files.list(dir)) {
                            for (Path p : files
                                    .filter(f -> f.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".json"))
                                    .sorted()
                                    .toList()) {
                                String name = MigrationPackSchema.BUNDLED_DIR + "/" + p.getFileName();
                                if (seen.add(name)) {
                                    out.add(name);
                                }
                            }
                        }
                    }
                }
            } catch (Exception e) {
                LOGGER.warn("Failed while listing bundled migration packs in mod file {}: {}", modFile, e.getMessage());
            }
        }
        out.sort(java.util.Comparator.naturalOrder());
        return out;
    }

    static void appendJarEntries(Path jarPath, Set<String> seen, List<String> out) throws java.io.IOException {
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry e = entries.nextElement();
                String n = e.getName();
                if (n.startsWith(MigrationPackSchema.BUNDLED_DIR + "/")
                        && n.length() > MigrationPackSchema.BUNDLED_DIR.length() + 1
                        && !n.substring(MigrationPackSchema.BUNDLED_DIR.length() + 1).contains("/")
                        && n.toLowerCase(java.util.Locale.ROOT).endsWith(".json")
                        && seen.add(n)) {
                    out.add(n);
                }
            }
        }
    }

    /**
     * Opens a stream on a bundled resource (pack resource path, e.g.
     * {@code migrations/chipped_1_18_2_to_1_21_1.json}). Tries the classloader first, then this
     * mod's own file (jar entry or plain file) — the latter is required in production, where the
     * classloader resolves individual mod-jar resources but the file path is the reliable
     * source. Callers must close the returned stream.
     *
     * @return a stream, or {@code null} when the resource cannot be found
     */
    static InputStream openBundledResource(String resourcePath) {
        InputStream in = MigrationPackLoader.class.getResourceAsStream("/" + resourcePath);
        if (in != null) {
            return in;
        }
        Path modFile = bundledModFile();
        if (modFile == null) {
            return null;
        }
        try {
            if (Files.isRegularFile(modFile)
                    && modFile.toString().toLowerCase(java.util.Locale.ROOT).endsWith(".jar")) {
                JarFile jar = new JarFile(modFile.toFile());
                java.util.zip.ZipEntry entry = jar.getEntry(resourcePath);
                if (entry == null) {
                    jar.close();
                    return null;
                }
                // Closing the entry stream alone leaves the JarFile handle open; close both.
                return new java.io.FilterInputStream(jar.getInputStream(entry)) {
                    @Override
                    public void close() throws IOException {
                        try {
                            super.close();
                        } finally {
                            jar.close();
                        }
                    }
                };
            }
            Path p = modFile.resolve(resourcePath);
            if (Files.isRegularFile(p)) {
                return Files.newInputStream(p);
            }
        } catch (IOException e) {
            LOGGER.warn("Failed to open bundled resource {}: {}", resourcePath, e.getMessage());
        }
        return null;
    }

    /**
     * Seeds the external pack directory with bundled packs that are not present yet. User-edited
     * files are never overwritten. Returns the list of files that were copied.
     */
    public static List<Path> seedExternalDirFromBundled() {
        List<Path> copied = new ArrayList<>();
        Path dir = externalDir();
        try {
            Files.createDirectories(dir);
            for (String resourcePath : listBundledResources()) {
                String fileName = resourcePath.substring(resourcePath.lastIndexOf('/') + 1);
                Path target = dir.resolve(fileName);
                if (Files.exists(target)) {
                    continue;
                }
                try (InputStream in = openBundledResource(resourcePath)) {
                    if (in == null) {
                        continue;
                    }
                    Files.copy(in, target);
                    copied.add(target);
                    LOGGER.info("Seeded bundled migration pack into config: {}", target);
                }
            }
        } catch (IOException e) {
            LOGGER.warn("Failed to seed external migration pack directory {}: {}", dir, e.getMessage());
        }
        return copied;
    }

    /**
     * Resolves duplicate pack ids: for each pack id the first occurrence wins (external packs are
     * scanned before bundled ones, so an external pack of the same id shadows the bundled one).
     * Later duplicates are dropped with a warning.
     */
    public static List<LoadedPack> resolveDuplicates(List<LoadedPack> packs) {
        Map<String, LoadedPack> byId = new LinkedHashMap<>();
        List<LoadedPack> out = new ArrayList<>();
        for (LoadedPack original : packs) {
            LoadedPack p = repairKnownPlotSources(repairKnownEconomyRename(repairKnownSulfurTargets(repairKnownCreateDecoTypo(original))));
            LoadedPack existing = byId.putIfAbsent(p.pack().id(), p);
            if (existing != null) {
                LOGGER.warn(
                        "Ignoring migration pack '{}' from {} — pack id already provided by {}",
                        p.pack().id(),
                        p.source(),
                        existing.source());
            } else {
                out.add(p);
            }
        }
        return out;
    }

    /** Upgrade verified shipped economy definitions; custom targets and conditions stay intact. */
    static LoadedPack repairKnownEconomyRename(LoadedPack loaded) {
        var pack = loaded.pack();
        if (pack.version() != 1 || !java.util.Set.of("calemieconomy_trading_posts", "city_coin_stacks",
                "economy_infrastructure", "remaining_recovery_1_0_5_ceconomynextgen").contains(pack.id())
                || !pack.requiredMods().equals(List.of("ceconomynextgen"))) return loaded;
        try (var input = openBundledResource("migrations/" + pack.id() + ".json")) {
            if (input == null) return loaded;
            var canonical = MigrationPackSchema.parse("bundled", new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            if (canonical.isError()) return loaded;
            var expected = canonical.pack().pack();
            var rules = new ArrayList<MigrationPackSchema.RawRule>();
            for (var r : pack.rules()) {
                String target = r.to() == null ? null : r.to().replace("ceconomynextgen:", "ceconomy:");
                rules.add(new MigrationPackSchema.RawRule(r.index(), r.from(), target, r.action(), r.classification(), r.when(), r.properties(), r.metadata()));
            }
            if (!rules.equals(expected.rules())) return loaded;
            LOGGER.warn("Upgrading shipped economy migration dependency and targets in memory for {}", loaded.source());
            return new LoadedPack(new MigrationPackSchema.RawPack(pack.id(), pack.version(), pack.description(),
                    List.of("ceconomy"), pack.strict(), pack.policies(), pack.fallbackBlock(), List.copyOf(rules), pack.legacyIds()), loaded.source());
        } catch (IOException failure) {
            LOGGER.warn("Unable to verify economy migration upgrade: {}", failure.getMessage());
            return loaded;
        }
    }

    /** The original registrations intentionally coexist until copied-world validation finishes. */
    static LoadedPack repairKnownPlotSources(LoadedPack loaded) {
        var pack = loaded.pack();
        if (!pack.id().equals("calemicrime_plots_to_cplots") || pack.version() != 1 || pack.rules().size() != 3) return loaded;
        var names = java.util.Set.of("region_protector", "rent_acceptor", "mine_generator");
        if (!pack.rules().stream().allMatch(r -> r.action().equals("migrate")
                && names.stream().anyMatch(n -> r.from().equals("calemicrime:" + n) && ("cplots:" + n).equals(r.to()))
                && r.when().isEmpty() && r.properties() == null)) return loaded;
        var rules = pack.rules().stream().map(r -> {
            var metadata = new java.util.HashMap<String, Object>(r.metadata());
            metadata.put("allow_existing_source", true);
            return new MigrationPackSchema.RawRule(r.index(), r.from(), r.to(), r.action(), r.classification(), r.when(), r.properties(), Map.copyOf(metadata));
        }).toList();
        return new LoadedPack(new MigrationPackSchema.RawPack(pack.id(), 2, pack.description(), pack.requiredMods(),
                pack.strict(), pack.policies(), pack.fallbackBlock(), rules, pack.legacyIds()), loaded.source());
    }

    /** Upgrade only the two obsolete shipped sulfur targets, including seeded config copies. */
    static LoadedPack repairKnownSulfurTargets(LoadedPack loaded) {
        var pack = loaded.pack();
        if (!pack.id().equals("remaining_recovery_1_0_5_nifty") || pack.version() != 1
                || pack.rules().size() != 2) return loaded;
        if (!pack.rules().stream().allMatch(r -> r.action().equals("migrate")
                && "nifty:sulfur_ore".equals(r.to())
                && (r.from().equals("thermal:sulfur_ore") || r.from().equals("thermal:deepslate_sulfur_ore")))) return loaded;
        var rules = pack.rules().stream().map(r -> new MigrationPackSchema.RawRule(r.index(), r.from(),
                r.from().replace("thermal:", "crimeadditions:"), r.action(), r.classification(),
                r.when(), r.properties(), r.metadata())).toList();
        LOGGER.warn("Upgrading obsolete shipped sulfur targets to CrimeAdditions for {}", loaded.source());
        return new LoadedPack(new MigrationPackSchema.RawPack(pack.id(), 2, pack.description(),
                List.of("crimeadditions"), pack.strict(), pack.policies(), pack.fallbackBlock(),
                rules, pack.legacyIds()), loaded.source());
    }

    /** Repair the exact bad target shipped in v1, including already seeded config copies. */
    static LoadedPack repairKnownCreateDecoTypo(LoadedPack loaded) {
        var pack = loaded.pack();
        if (!pack.id().equals("createdeco_1_18_to_1_21") || pack.version() != 1) return loaded;
        boolean changed = false;
        var rules = new ArrayList<MigrationPackSchema.RawRule>();
        for (var rule : pack.rules()) {
            if (rule.from().equals("createdeco:polished_iron_bars_overlay")
                    && "minecraft:iron_bars_overlay".equals(rule.to()) && rule.action().equals("migrate")) {
                rule = new MigrationPackSchema.RawRule(rule.index(), rule.from(), "minecraft:iron_bars",
                        rule.action(), rule.classification(), rule.when(), rule.properties(), rule.metadata());
                changed = true;
            }
            rules.add(rule);
        }
        if (!changed) return loaded;
        LOGGER.warn("Correcting known v1 Create Deco iron-bars target in memory for {}", loaded.source());
        return new LoadedPack(new MigrationPackSchema.RawPack(pack.id(), pack.version(), pack.description(),
                pack.requiredMods(), pack.strict(), pack.policies(), pack.fallbackBlock(),
                List.copyOf(rules), pack.legacyIds()), loaded.source());
    }
}
