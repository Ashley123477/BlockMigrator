package com.ashley.blockmigrator.audit;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import com.electronwill.nightconfig.toml.TomlParser;
import com.google.gson.GsonBuilder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.neoforged.fml.ModList;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.config.ModConfigs;
import net.neoforged.neoforge.common.ModConfigSpec;

/** Read-only schemas and value validation; never loads a world or writes source configs. */
final class RetainedConfigCapture {
    static void capture(Path game) throws Exception {
        if (!game.getFileName().toString().equals("run-retained-config-audit"))
            throw new IllegalStateException("Config audit requires its dedicated game directory");
        Path reference = Path.of(System.getProperty("config.audit.reference")).toAbsolutePath().normalize();
        var output = new ArrayList<Object>();
        for (var config : ModConfigs.getFileMap().values().stream()
                .sorted(java.util.Comparator.comparing(ModConfig::getFileName)).toList()) {
            var row = new LinkedHashMap<String, Object>();
            row.put("mod", config.getModId()); row.put("type", config.getType().name());
            row.put("file", config.getFileName()); row.put("specClass", config.getSpec().getClass().getName());
            Path root = reference.resolve("server-files/config");
            Path override = reference.resolve("world-reference/serverconfig").resolve(config.getFileName());
            boolean worldOverride = config.getType() == ModConfig.Type.SERVER && Files.isRegularFile(override);
            Path source = worldOverride ? override : root.resolve(config.getFileName());
            row.put("effectiveScope", worldOverride ? "serverconfig" : "config");
            row.put("filePresent", Files.isRegularFile(source));
            if (!Files.isRegularFile(source) && config.getFileName().startsWith("crime/")) {
                String oldName = Path.of(config.getFileName()).getFileName().toString();
                var candidates = new ArrayList<Path>();
                // CalemiCrime 2.0.62 migrates all three older layouts, including
                // world overrides, before NeoForge chooses its effective file.
                boolean nestedCrime = config.getFileName().startsWith("crime/calemicrime/");
                if (config.getType() == ModConfig.Type.SERVER) {
                    Path oldWorldRoot = reference.resolve("world-reference/serverconfig");
                    if (nestedCrime) {
                        candidates.add(oldWorldRoot.resolve("crime").resolve(oldName));
                        candidates.add(oldWorldRoot.resolve("calemicrime").resolve(oldName));
                    }
                    candidates.add(oldWorldRoot.resolve(oldName));
                }
                if (nestedCrime) {
                    candidates.add(root.resolve("crime").resolve(oldName));
                    candidates.add(root.resolve("calemicrime").resolve(oldName));
                }
                candidates.add(root.resolve(oldName));
                for (Path candidate : candidates) {
                    if (!Files.isRegularFile(candidate)) continue;
                    source = candidate;
                    Path oldWorldRoot = reference.resolve("world-reference/serverconfig");
                    boolean fromWorld = candidate.startsWith(oldWorldRoot);
                    row.put("relocationCandidate", (fromWorld ? "serverconfig/" : "config/")
                            + (fromWorld ? oldWorldRoot : root).relativize(candidate).toString().replace('\\', '/'));
                    break;
                }
            }
            if (config.getSpec() instanceof ModConfigSpec spec) {
                UnmodifiableConfig values = null;
                if (Files.isRegularFile(source)) {
                    try (var reader = Files.newBufferedReader(source)) { values = new TomlParser().parse(reader); }
                }
                var entries = new ArrayList<Object>();
                flatten(spec.getSpec(), List.of(), values, entries);
                row.put("entries", entries);
            }
            output.add(row);
        }
        Path destination = Path.of(System.getProperty("config.audit.output"));
        Files.createDirectories(destination.getParent());
        Files.writeString(destination, new GsonBuilder().setPrettyPrinting().create().toJson(output));
        var versions = new java.util.TreeMap<String, String>();
        for (var mod : ModList.get().getMods()) versions.put(mod.getModId(), mod.getVersion().toString());
        Files.writeString(destination.resolveSibling("loaded-mod-versions.json"),
                new GsonBuilder().setPrettyPrinting().create().toJson(versions));
        System.out.println("RETAINED_CONFIG_CAPTURE_COMPLETE configs=" + output.size());
    }

    private static void flatten(UnmodifiableConfig schema, List<String> prefix,
            UnmodifiableConfig values, List<Object> result) {
        for (var entry : schema.entrySet()) {
            var path = new ArrayList<>(prefix); path.add(entry.getKey());
            if (entry.getValue() instanceof UnmodifiableConfig child) {
                flatten(child, path, values, result);
            } else if (entry.getValue() instanceof ModConfigSpec.ValueSpec spec) {
                var row = new LinkedHashMap<String, Object>(); row.put("path", path);
                boolean sensitive = String.join(".", path).toLowerCase().matches(".*(password|secret|credential|access.?token|api.?key|private.?key).*" );
                row.put("sensitiveRedacted", sensitive);
                row.put("present", values != null && values.contains(path));
                if (!sensitive) {
                    row.put("default", safe(spec.getDefault(), 0)); row.put("comment", spec.getComment());
                    if (values != null && values.contains(path)) {
                        Object value = values.get(path); row.put("value", safe(value, 0));
                        row.put("valid", spec.test(value));
                    }
                }
                result.add(row);
            }
        }
    }

    private static Object safe(Object value, int depth) {
        if (value == null || value instanceof String || value instanceof Boolean) return value;
        if (value instanceof Number number) return number.toString();
        if (value instanceof Enum<?> option) return option.name();
        if (depth > 12) return "[nested value omitted]";
        if (value instanceof UnmodifiableConfig config) return safe(config.valueMap(), depth + 1);
        if (value instanceof Map<?, ?> map) {
            var result = new LinkedHashMap<String, Object>();
            map.forEach((key, item) -> result.put(String.valueOf(key), safe(item, depth + 1)));
            return result;
        }
        if (value instanceof Iterable<?> values) {
            var result = new ArrayList<Object>();
            values.forEach(item -> result.add(safe(item, depth + 1))); return result;
        }
        return Map.of("opaqueType", value.getClass().getName(), "display", String.valueOf(value));
    }
}
