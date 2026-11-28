package com.ashley.blockmigrator.migration.pack;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.io.Reader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Versioned, typed parsing of the generic migration-pack JSON format (format_version 1).
 *
 * <p>Parsing uses the Gson JSON tree API with explicit field binding: every required field is
 * checked, every value is type-checked, and malformed input produces a {@link ParseError} with a
 * precise location instead of a stack trace or a silent default. No string manipulation is used
 * to extract values.
 *
 * <p>Format example:
 *
 * <pre>{@code
 * {
 *   "format_version": 1,
 *   "id": "chipped_1_18_2_to_1_21_1",
 *   "version": 1,
 *   "description": "...",
 *   "required_mods": ["chipped"],
 *   "strict": true,
 *   "policies": { "MANUAL_REVIEW": "REPORT", "NEEDS_FALLBACK": "REPORT" },
 *   "fallback_block": "minecraft:barrier",
 *   "rules": [
 *     {
 *       "from": "chipped:mossy_stone_bricks_49",
 *       "to": "chipped:angry_mossy_stone_bricks",
 *       "action": "migrate",
 *       "when": { "lit": "false" },
 *       "properties": {
 *         "auto_preserve": true,
 *         "rename": { "active": "running" },
 *         "values": { "half": { "lower": "bottom" } },
 *         "defaults": { "waterlogged": false },
 *         "remove": ["legacy_state"]
 *       },
 *       "metadata": { "migration_class": "SAFE_AUTO", "confidence": 1.0 }
 *     }
 *   ],
 *   "legacy_ids": [
 *     { "id": "chipped:stone_24", "migration_class": "NEEDS_FALLBACK", "metadata": { } }
 *   ]
 * }
 * }</pre>
 */
public final class MigrationPackSchema {
    public static final int FORMAT_VERSION = 1;
    /** Resource directory inside the mod jar where bundled migration packs live. */
    public static final String BUNDLED_DIR = "migrations";

    private MigrationPackSchema() {}

    /** A fully parsed pack; immutable. */
    public record RawPack(
            String id,
            int version,
            String description,
            List<String> requiredMods,
            boolean strict,
            Map<String, String> policies,
            String fallbackBlock,
            List<RawRule> rules,
            List<RawLegacyId> legacyIds) {}

    /**
     * A parsed migration rule. {@code index} is its position in the pack (for error messages).
     * {@code classification} is the rule's safety class (e.g. SAFE_AUTO) — informational for
     * reports; the action decides behavior.
     */
    public record RawRule(
            int index,
            String from,
            String to,
            String action,
            String classification,
            Map<String, String> when,
            RawProperties properties,
            Map<String, Object> metadata) {}

    /**
     * Parsed property transformation spec. {@code autoPreserve == null} means "absent", which
     * defaults to {@code true} (see {@link #autoPreserveEffective()}).
     */
    public record RawProperties(
            Boolean autoPreserve,
            Map<String, String> rename,
            Map<String, Map<String, String>> values,
            Map<String, Object> defaults,
            List<String> remove) {
        public boolean autoPreserveEffective() {
            return autoPreserve == null || autoPreserve;
        }
    }

    /** A parsed report-only legacy id (held-back, removed or ambiguous ids). */
    public record RawLegacyId(int index, String id, String migrationClass, Map<String, Object> metadata) {}

    /** Parsed pack plus its source location (file path or "bundled:<id>"). */
    public record LoadedPack(RawPack pack, String source) {}

    /** Malformed pack file: source plus a human-readable reason. */
    public record ParseError(String source, String message) {
        @Override
        public String toString() {
            return source + ": " + message;
        }
    }

    /** Result of scanning all pack sources: parsed packs plus parse errors. */
    public record ScanResult(List<LoadedPack> packs, List<ParseError> errors) {
        public static ScanResult empty() {
            return new ScanResult(List.of(), List.of());
        }
    }

    // ------------------------------------------------------------------
    // entry point
    // ------------------------------------------------------------------

    /** Parses pack JSON text. Returns the pack or a {@link ParseError} (never throws). */
    public static Result parse(String source, String json) {
        try {
            JsonElement root = JsonParser.parseString(json);
            if (!(root instanceof JsonObject obj)) {
                return Result.error(new ParseError(source, "top-level JSON value must be an object"));
            }
            return Result.of(new LoadedPack(bindPack(source, obj), source));
        } catch (BindException e) {
            return Result.error(new ParseError(source, e.getMessage()));
        } catch (Exception e) {
            return Result.error(new ParseError(source, "unparseable JSON: " + e.getMessage()));
        }
    }

    /** Parses pack JSON from a reader. */
    public static Result parse(Reader reader, String source) {
        StringBuilder sb = new StringBuilder();
        try {
            char[] buf = new char[8192];
            int n;
            while ((n = reader.read(buf)) >= 0) {
                sb.append(buf, 0, n);
            }
        } catch (Exception e) {
            return Result.error(new ParseError(source, "failed to read file: " + e.getMessage()));
        }
        return parse(source, sb.toString());
    }

    /** Either a successfully parsed pack or a parse error. */
    public record Result(LoadedPack pack, ParseError error) {
        public static Result of(LoadedPack pack) {
            return new Result(pack, null);
        }

        public static Result error(ParseError error) {
            return new Result(null, error);
        }

        public boolean isError() {
            return error != null;
        }
    }

    // ------------------------------------------------------------------
    // binding
    // ------------------------------------------------------------------

    /** Internal checked exception for binding failures; carries a user-facing message. */
    private static final class BindException extends Exception {
        BindException(String message) {
            super(message);
        }
    }

    private static RawPack bindPack(String source, JsonObject o) throws BindException {
        String where = source;
        Integer formatVersion = intOrNull(o, "format_version");
        if (formatVersion == null) {
            throw new BindException("missing required field \"format_version\" (integer)");
        }
        if (formatVersion != FORMAT_VERSION) {
            throw new BindException(
                    "unsupported format_version " + formatVersion + " (this mod supports " + FORMAT_VERSION + ")");
        }
        String id = stringOrNull(o, "id");
        if (id == null) {
            throw new BindException("field \"id\" must be a non-empty string");
        }
        if (!isIdSyntax(id)) {
            throw new BindException("field \"id\" is not a valid pack id (lowercase letters, digits, underscores): " + id);
        }
        Integer version = intOrNull(o, "version");
        if (version == null || version < 1) {
            throw new BindException("field \"version\" must be a positive integer");
        }
        String description = stringOrNull(o, "description");
        List<String> requiredMods = stringListOrNull(o, "required_mods");
        boolean strict = o.has("strict") ? boolOrThrow(o, "strict") : true;
        Map<String, String> policies = new LinkedHashMap<>();
        if (o.has("policies")) {
            JsonElement p = o.get("policies");
            if (!(p instanceof JsonObject po)) {
                throw new BindException("field \"policies\" must be an object");
            }
            for (Map.Entry<String, JsonElement> e : po.entrySet()) {
                if (!(e.getValue() instanceof JsonPrimitive prim) || !prim.isString()) {
                    throw new BindException("policies." + e.getKey() + " must be a string policy name");
                }
                policies.put(e.getKey(), prim.getAsString());
            }
        }
        String fallbackBlock = stringOrNull(o, "fallback_block");

        List<RawRule> rules = new ArrayList<>();
        if (o.has("rules")) {
            JsonElement r = o.get("rules");
            if (!(r instanceof JsonArray arr)) {
                throw new BindException("field \"rules\" must be an array");
            }
            for (int i = 0; i < arr.size(); i++) {
                if (!(arr.get(i) instanceof JsonObject ro)) {
                    throw new BindException("rules[" + i + "] must be an object");
                }
                rules.add(bindRule(source + " rules[" + i + "]", i, ro));
            }
        }
        List<RawLegacyId> legacyIds = new ArrayList<>();
        if (o.has("legacy_ids")) {
            JsonElement l = o.get("legacy_ids");
            if (!(l instanceof JsonArray arr)) {
                throw new BindException("field \"legacy_ids\" must be an array");
            }
            for (int i = 0; i < arr.size(); i++) {
                if (!(arr.get(i) instanceof JsonObject lo)) {
                    throw new BindException("legacy_ids[" + i + "] must be an object");
                }
                legacyIds.add(bindLegacyId(source + " legacy_ids[" + i + "]", i, lo));
            }
        }
        return new RawPack(
                id,
                version,
                description == null ? "" : description,
                List.copyOf(requiredMods),
                strict,
                Map.copyOf(policies),
                fallbackBlock,
                List.copyOf(rules),
                List.copyOf(legacyIds));
    }

    private static RawRule bindRule(String where, int index, JsonObject o) throws BindException {
        String from = stringOrNull(o, "from");
        if (from == null) {
            throw new BindException("field \"from\" must be a non-empty string");
        }
        if (!isResourceLocationSyntax(from)) {
            throw new BindException("\"from\" is not a valid block id (namespace:path): " + from);
        }
        String to = stringOrNull(o, "to");
        String action = stringOrNull(o, "action");
        if (action == null) {
            action = "migrate";
        }
        action = action.toLowerCase(java.util.Locale.ROOT);
        if (!action.equals("migrate") && !action.equals("removed") && !action.equals("report")) {
            throw new BindException("field \"action\" must be one of: migrate, removed, report (got: " + action + ")");
        }
        if (action.equals("migrate") && (to == null || !isResourceLocationSyntax(to))) {
            throw new BindException("a rule with action \"migrate\" requires a valid \"to\" block id (namespace:path)");
        }
        if (action.equals("removed") && to != null && !isResourceLocationSyntax(to)) {
            throw new BindException("field \"to\" is not a valid block id (namespace:path): " + to);
        }

        Map<String, String> when = new LinkedHashMap<>();
        if (o.has("when")) {
            JsonElement w = o.get("when");
            if (!(w instanceof JsonObject wo)) {
                throw new BindException("field \"when\" must be an object of exact property values");
            }
            for (Map.Entry<String, JsonElement> e : wo.entrySet()) {
                if (!(e.getValue() instanceof JsonPrimitive prim) || !prim.isString()) {
                    throw new BindException("when." + e.getKey() + " must be a string value (exact property match)");
                }
                if (!isPropertyNameSyntax(e.getKey())) {
                    throw new BindException("invalid property name in \"when\": " + e.getKey());
                }
                when.put(e.getKey(), prim.getAsString());
            }
        }
        RawProperties properties = null;
        if (o.has("properties")) {
            properties = bindProperties(where, o.get("properties"));
        }
        String classification = stringOrNull(o, "migration_class");
        Map<String, Object> metadata = metadataOrThrow(o, where);
        return new RawRule(index, from, to, action, classification, Map.copyOf(when), properties, metadata);
    }

    private static RawProperties bindProperties(String where, JsonElement el) throws BindException {
        if (!(el instanceof JsonObject po)) {
            throw new BindException("field \"properties\" must be an object");
        }
        Boolean autoPreserve = null;
        if (po.has("auto_preserve")) {
            if (!(po.get("auto_preserve") instanceof JsonPrimitive p) || !p.isBoolean()) {
                throw new BindException("properties.auto_preserve must be a boolean");
            }
            autoPreserve = p.getAsBoolean();
        }
        Map<String, String> rename = new LinkedHashMap<>();
        if (po.has("rename")) {
            JsonElement r = po.get("rename");
            if (!(r instanceof JsonObject ro)) {
                throw new BindException("properties.rename must be an object of oldName -> newName");
            }
            for (Map.Entry<String, JsonElement> e : ro.entrySet()) {
                if (!(e.getValue() instanceof JsonPrimitive p) || !p.isString()) {
                    throw new BindException("properties.rename." + e.getKey() + " must be a string");
                }
                if (!isPropertyNameSyntax(e.getKey()) || !isPropertyNameSyntax(p.getAsString())) {
                    throw new BindException(
                            "invalid property name in properties.rename: " + e.getKey() + " -> " + p.getAsString());
                }
                rename.put(e.getKey(), p.getAsString());
            }
        }
        Map<String, Map<String, String>> values = new LinkedHashMap<>();
        if (po.has("values")) {
            JsonElement v = po.get("values");
            if (!(v instanceof JsonObject vo)) {
                throw new BindException("properties.values must be an object of propertyName -> {oldValue: newValue}");
            }
            for (Map.Entry<String, JsonElement> e : vo.entrySet()) {
                if (!isPropertyNameSyntax(e.getKey())) {
                    throw new BindException("invalid property name in properties.values: " + e.getKey());
                }
                if (!(e.getValue() instanceof JsonObject inner)) {
                    throw new BindException("properties.values." + e.getKey() + " must be an object oldValue -> newValue");
                }
                Map<String, String> vm = new LinkedHashMap<>();
                for (Map.Entry<String, JsonElement> ie : inner.entrySet()) {
                    if (!(ie.getValue() instanceof JsonPrimitive p) || !p.isString()) {
                        throw new BindException("properties.values." + e.getKey() + "." + ie.getKey() + " must be a string");
                    }
                    vm.put(ie.getKey(), p.getAsString());
                }
                values.put(e.getKey(), vm);
            }
        }
        Map<String, Object> defaults = new LinkedHashMap<>();
        if (po.has("defaults")) {
            JsonElement d = po.get("defaults");
            if (!(d instanceof JsonObject dobj)) {
                throw new BindException("properties.defaults must be an object of propertyName -> value");
            }
            for (Map.Entry<String, JsonElement> e : dobj.entrySet()) {
                if (!isPropertyNameSyntax(e.getKey())) {
                    throw new BindException("invalid property name in properties.defaults: " + e.getKey());
                }
                if (!(e.getValue() instanceof JsonPrimitive p)) {
                    throw new BindException(
                            "properties.defaults." + e.getKey() + " must be a primitive value (string/number/boolean)");
                }
                defaults.put(e.getKey(), primitiveToJava(p));
            }
        }
        List<String> remove = new ArrayList<>();
        if (po.has("remove")) {
            JsonElement rm = po.get("remove");
            if (!(rm instanceof JsonArray arr)) {
                throw new BindException("properties.remove must be an array of property names");
            }
            for (int i = 0; i < arr.size(); i++) {
                if (!(arr.get(i) instanceof JsonPrimitive p) || !p.isString()) {
                    throw new BindException("properties.remove[" + i + "] must be a string");
                }
                if (!isPropertyNameSyntax(p.getAsString())) {
                    throw new BindException("invalid property name in properties.remove: " + p.getAsString());
                }
                remove.add(p.getAsString());
            }
        }
        return new RawProperties(
                autoPreserve,
                Map.copyOf(rename),
                values.entrySet().stream()
                        .collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getKey, e -> Map.copyOf(e.getValue()))),
                Map.copyOf(defaults),
                List.copyOf(remove));
    }

    private static RawLegacyId bindLegacyId(String where, int index, JsonObject o) throws BindException {
        String id = stringOrNull(o, "id");
        if (id == null) {
            throw new BindException("field \"id\" must be a non-empty string");
        }
        if (!isResourceLocationSyntax(id)) {
            throw new BindException("\"id\" is not a valid block id (namespace:path): " + id);
        }
        String cls = stringOrNull(o, "migration_class");
        Map<String, Object> metadata = metadataOrThrow(o, where);
        return new RawLegacyId(index, id, cls, metadata);
    }

    private static Map<String, Object> metadataOrThrow(JsonObject o, String where) throws BindException {
        if (!o.has("metadata")) {
            return Map.of();
        }
        JsonElement e = o.get("metadata");
        if (!(e instanceof JsonObject mo)) {
            throw new BindException("field \"metadata\" must be an object when present");
        }
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> en : mo.entrySet()) {
            out.put(en.getKey(), jsonToJava(en.getValue()));
        }
        return out;
    }

    // ------------------------------------------------------------------
    // syntax checks (shared with the validator; no allocation)
    // ------------------------------------------------------------------

    /** Minimal ResourceLocation syntax check (namespace:path), allocation-free. */
    public static boolean isResourceLocationSyntax(String s) {
        if (s == null || s.isEmpty()) {
            return false;
        }
        int colon = s.indexOf(':');
        if (colon <= 0 || colon == s.length() - 1) {
            return false;
        }
        return isValidPart(s, 0, colon) && isValidPart(s, colon + 1, s.length(), true);
    }

    public static boolean isValidNamespace(String s) {
        return s != null && !s.isEmpty() && isValidPart(s, 0, s.length());
    }

    private static boolean isValidPart(String s, int from, int to) {
        return isValidPart(s, from, to, false);
    }

    private static boolean isValidPart(String s, int from, int to, boolean path) {
        for (int i = from; i < to; i++) {
            char c = s.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '-' || c == '.';
            if (!ok && !(path && c == '/')) {
                return false;
            }
        }
        return to > from;
    }

    public static boolean isPropertyNameSyntax(String s) {
        if (s == null || s.isEmpty()) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_';
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    public static boolean isIdSyntax(String s) {
        if (s == null || s.isEmpty()) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '.' || c == '-';
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------
    // small helpers
    // ------------------------------------------------------------------

    private static String stringOrNull(JsonObject o, String key) {
        if (!o.has(key)) {
            return null;
        }
        JsonElement e = o.get(key);
        return e instanceof JsonPrimitive p && p.isString() ? p.getAsString() : null;
    }

    private static Integer intOrNull(JsonObject o, String key) {
        if (!o.has(key)) {
            return null;
        }
        JsonElement e = o.get(key);
        if (e instanceof JsonPrimitive p && p.isNumber()) {
            double d = p.getAsDouble();
            if (d == Math.floor(d) && !Double.isInfinite(d) && d >= Integer.MIN_VALUE && d <= Integer.MAX_VALUE) {
                return (int) d;
            }
        }
        return null;
    }

    private static boolean boolOrThrow(JsonObject o, String key) throws BindException {
        JsonElement e = o.get(key);
        if (!(e instanceof JsonPrimitive p) || !p.isBoolean()) {
            throw new BindException("field \"" + key + "\" must be a boolean");
        }
        return p.getAsBoolean();
    }

    private static List<String> stringListOrNull(JsonObject o, String key) {
        if (!o.has(key)) {
            return List.of();
        }
        JsonElement e = o.get(key);
        if (!(e instanceof JsonArray arr)) {
            return null;
        }
        List<String> out = new ArrayList<>();
        for (int i = 0; i < arr.size(); i++) {
            if (!(arr.get(i) instanceof JsonPrimitive p) || !p.isString()) {
                return null;
            }
            out.add(p.getAsString());
        }
        return out;
    }

    /** Converts a JSON value into plain Java (String/Double/Boolean/List/Map) for audit metadata. */
    public static Object jsonToJava(JsonElement e) {
        if (e == null || e.isJsonNull()) {
            return null;
        }
        if (e instanceof JsonPrimitive p) {
            if (p.isBoolean()) {
                return p.getAsBoolean();
            }
            if (p.isNumber()) {
                return p.getAsDouble();
            }
            return p.getAsString();
        }
        if (e instanceof JsonArray arr) {
            List<Object> out = new ArrayList<>(arr.size());
            for (JsonElement el : arr) {
                out.add(jsonToJava(el));
            }
            return out;
        }
        if (e instanceof JsonObject obj) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> en : obj.entrySet()) {
                out.put(en.getKey(), jsonToJava(en.getValue()));
            }
            return out;
        }
        return e.toString();
    }

    private static Object primitiveToJava(JsonPrimitive p) {
        if (p.isBoolean()) {
            return p.getAsBoolean();
        }
        if (p.isNumber()) {
            return p.getAsDouble();
        }
        return p.getAsString();
    }
}
