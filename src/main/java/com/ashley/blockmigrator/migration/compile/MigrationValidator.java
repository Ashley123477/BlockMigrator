package com.ashley.blockmigrator.migration.compile;

import com.ashley.blockmigrator.migration.MigrationAction;
import com.ashley.blockmigrator.migration.MigrationClass;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema.LoadedPack;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema.RawLegacyId;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema.RawPack;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema.RawProperties;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema.RawRule;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

/**
 * Validates raw (parsed, not yet compiled) migration packs against the registry and against
 * themselves. Produces errors (a pack with any error is rejected) and warnings (rejected too in
 * strict packs). All checks are static and side-effect free.
 */
public final class MigrationValidator {
    private MigrationValidator() {}

    /** Validation outcome for one pack. */
    public record PackValidation(
            String packId, boolean valid, boolean strict, List<String> errors, List<String> warnings,
            Map<MigrationClass, Integer> heldBackCounts, int automaticRuleCount, List<String> missingMods) {}

    /**
     * Validates one loaded pack.
     *
     * @param loaded the parsed pack and its source description
     * @param activeMods the ids of currently loaded mods (for required_mods reporting)
     */
    public static PackValidation validate(LoadedPack loaded, Set<String> activeMods) {
        RawPack pack = loaded.pack();
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        String where = loaded.source() + " (pack '" + pack.id() + "')";

        // ---- pack-level checks ----
        if (pack.id() == null || pack.id().isBlank()) {
            errors.add(where + ": pack is missing its 'id'");
        }
        // The JSON binder already validates format_version. RawPack.version is
        // the independently incremented content revision, not the schema version.
        if (pack.version() < 1) {
            errors.add(where + ": pack revision must be a positive integer");
        }
        List<String> missingMods = new ArrayList<>();
        if (pack.requiredMods() != null) {
            for (String m : pack.requiredMods()) {
                if (!MigrationPackSchema.isIdSyntax(m)) {
                    errors.add(where + ": required_mods entry is not a valid mod id: " + m);
                } else if (!activeMods.contains(m)) {
                    missingMods.add(m);
                }
            }
        }

        int automaticRules = 0;
        Map<MigrationClass, Integer> heldBack = new HashMap<>();

        // rule (from, when-canonical) -> pack+index, for duplicate detection
        Map<String, String> ruleKeys = new HashMap<>();

        // ---- rules ----
        if (pack.rules() != null) {
            for (RawRule rule : pack.rules()) {
                String rw = where + " rule #" + rule.index();
                MigrationAction action = parseAction(rule, rw, errors);
                if (action == null) {
                    continue;
                }
                if (!MigrationPackSchema.isResourceLocationSyntax(rule.from())) {
                    errors.add(rw + ": 'from' is not a valid block id: " + rule.from());
                    continue;
                }
                ResourceLocation fromRl = ResourceLocation.tryParse(rule.from());
                if (fromRl == null) {
                    errors.add(rw + ": 'from' is not a valid resource location: " + rule.from());
                    continue;
                }
                boolean approvedExistingSource = action == MigrationAction.MIGRATE
                        && rule.metadata() != null
                        && Boolean.TRUE.equals(rule.metadata().get("allow_existing_source"));
                if (BuiltInRegistries.BLOCK.getOptional(fromRl).isPresent() && !approvedExistingSource) {
                    errors.add(rw + ": 'from' is a block that exists in the current registry; migration sources must be legacy/removed ids: " + rule.from());
                    continue;
                }

                TargetStateMetadata target = null;
                if (action == MigrationAction.MIGRATE) {
                    if (!MigrationPackSchema.isResourceLocationSyntax(rule.to())) {
                        errors.add(rw + ": MIGRATE rule has no valid 'to': " + rule.to());
                        continue;
                    }
                    ResourceLocation toRl = ResourceLocation.tryParse(rule.to());
                    if (toRl == null || BuiltInRegistries.BLOCK.getOptional(toRl).isEmpty()) {
                        errors.add(rw + ": target block does not exist in the registry: " + rule.to());
                        continue;
                    }
                    target = TargetStateMetadata.of(toRl);
                    validateProperties(rw, rule.properties(), target, errors, warnings);
                    automaticRules++;
                } else {
                    if (rule.to() != null && !rule.to().isBlank()) {
                        errors.add(rw + ": " + action + " rules must not define a 'to'");
                        continue;
                    }
                    if (rule.properties() != null) {
                        warnings.add(rw + ": properties on a " + action + " rule are ignored");
                    }
                    MigrationClass ruleCls = heldBackClass(rule);
                    if (ruleCls == MigrationClass.GLOBAL_MISSING) {
                        errors.add(rw + ": migration_class GLOBAL_MISSING is runtime-assigned (ids absent "
                                + "from the current registry) and not allowed in packs");
                        continue;
                    }
                    heldBack.merge(ruleCls, 1, Integer::sum);
                }

                // when-map checks
                if (rule.when() != null) {
                    for (Map.Entry<String, String> e : rule.when().entrySet()) {
                        if (!MigrationPackSchema.isPropertyNameSyntax(e.getKey())) {
                            errors.add(rw + ": 'when' key is not a valid property name: " + e.getKey());
                        }
                        if (e.getValue() == null) {
                            errors.add(rw + ": 'when' value for " + e.getKey() + " must be a string");
                        }
                    }
                }

                // duplicate detection: same from + same condition
                String key = rule.from() + "|" + canonicalWhen(rule.when());
                String prev = ruleKeys.put(key, rw);
                if (prev != null) {
                    errors.add(rw + ": duplicate rule (same 'from' and 'when') as " + prev);
                }
            }
        }

        // ---- legacy ids ----
        if (pack.legacyIds() != null) {
            Set<String> seen = new HashSet<>();
            for (RawLegacyId lid : pack.legacyIds()) {
                String lw = where + " legacy_id #" + lid.index();
                if (!MigrationPackSchema.isResourceLocationSyntax(lid.id())) {
                    errors.add(lw + ": id is not a valid block id: " + lid.id());
                    continue;
                }
                if (!seen.add(lid.id())) {
                    errors.add(lw + ": duplicate legacy_id: " + lid.id());
                    continue;
                }
                ResourceLocation rl = ResourceLocation.tryParse(lid.id());
                if (rl != null && BuiltInRegistries.BLOCK.getOptional(rl).isPresent()) {
                    errors.add(lw + ": legacy_id is a modern block: " + lid.id());
                    continue;
                }
                MigrationClass cls = MigrationClass.parseLenient(lid.migrationClass());
                if (cls == MigrationClass.UNCLASSIFIED) {
                    errors.add(lw + ": missing or unknown migration_class: " + lid.migrationClass());
                } else if (cls == MigrationClass.UNRECOGNIZED) {
                    errors.add(lw + ": migration_class UNRECOGNIZED is not allowed in packs");
                } else if (cls == MigrationClass.GLOBAL_MISSING) {
                    errors.add(lw + ": migration_class GLOBAL_MISSING is runtime-assigned (ids absent "
                            + "from the current registry) and not allowed in packs");
                } else {
                    heldBack.merge(cls, 1, Integer::sum);
                }
            }
        }

        // ---- cycle detection (MIGRATE rules only) ----
        // A cycle of length >= 2 is structurally impossible: every source must be ABSENT from
        // the registry while every target must be PRESENT in it, so a target can never be the
        // source of another rule. The only cycle to guard against is the self-loop, which is
        // already rejected above (from must not be modern, to must be modern). Kept as an
        // explicit check for defense in depth.
        if (pack.rules() != null) {
            for (RawRule rule : pack.rules()) {
                if (rule.from() != null && rule.to() != null
                        && rule.from().equals(rule.to()) && isMigrate(rule) && !legacyStateRewrite(rule)) {
                    errors.add(where + " rule #" + rule.index() + ": rule maps an id to itself (cycle): " + rule.from());
                }
            }
        }

        boolean strict = pack.strict();
        boolean valid = errors.isEmpty() && (!strict || warnings.isEmpty());
        return new PackValidation(pack.id(), valid, strict, List.copyOf(errors), List.copyOf(warnings),
                heldBack, automaticRules, List.copyOf(missingMods));
    }

    /** A registered ID may lose a legacy property or one of its enum values.
     * The removed, now-invalid predicate makes this rewrite impossible to match on a modern state,
     * and impossible to match again on its own output. Unconditional self loops stay invalid. */
    private static boolean legacyStateRewrite(RawRule rule) {
        if(rule.metadata()==null||!Boolean.TRUE.equals(rule.metadata().get("allow_existing_source"))
                ||rule.when()==null||rule.properties()==null||rule.properties().remove()==null)return false;
        var id=ResourceLocation.tryParse(rule.from());if(id==null)return false;
        var block=BuiltInRegistries.BLOCK.getOptional(id);if(block.isEmpty())return false;
        return rule.when().entrySet().stream().anyMatch(entry -> {
            if (entry.getValue() == null) return false;
            var property = block.get().getStateDefinition().getProperty(entry.getKey());
            return rule.properties().remove().contains(entry.getKey())
                    && (property == null || property.getValue(entry.getValue()).isEmpty());
        });
    }

    private static boolean isMigrate(RawRule rule) {
        if (rule.action() == null) {
            return rule.to() != null && !rule.to().isBlank();
        }
        return "migrate".equalsIgnoreCase(rule.action().trim());
    }

    /**
     * Resolves the action. The schema binder already guarantees a non-null valid action
     * ({@code migrate} rules must carry a {@code to}), so this is a straight enum conversion.
     */
    private static MigrationAction parseAction(RawRule rule, String where, List<String> errors) {
        MigrationAction a = MigrationAction.parseLenient(rule.action());
        if (a == null) {
            errors.add(where + ": unknown action: " + rule.action());
        }
        return a;
    }

    private static MigrationClass heldBackClass(RawRule rule) {
        MigrationClass c = MigrationClass.parseLenient(rule.classification());
        return c == null ? MigrationClass.UNCLASSIFIED : c;
    }

    private static String canonicalWhen(Map<String, String> when) {
        if (when == null || when.isEmpty()) {
            return "";
        }
        return when.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(e -> e.getKey() + "=" + (e.getValue() == null ? "" : e.getValue()))
                .reduce((a, b) -> a + "," + b)
                .orElse("");
    }

    // ------------------------------------------------------------------
    // property spec validation
    // ------------------------------------------------------------------

    private static void validateProperties(
            String where, RawProperties props, TargetStateMetadata target, List<String> errors, List<String> warnings) {
        if (props == null) {
            return;
        }
        // rename: old -> new
        Set<String> renameTargets = new HashSet<>();
        if (props.rename() != null) {
            for (Map.Entry<String, String> e : props.rename().entrySet()) {
                String oldName = e.getKey();
                String newName = e.getValue();
                if (!MigrationPackSchema.isPropertyNameSyntax(oldName)) {
                    errors.add(where + ": rename key is not a valid property name: " + oldName);
                }
                if (!MigrationPackSchema.isPropertyNameSyntax(newName)) {
                    errors.add(where + ": rename target is not a valid property name: " + newName);
                }
                if (target.property(newName) == null) {
                    errors.add(where + ": rename target property does not exist on target: " + newName);
                } else if (!renameTargets.add(newName)) {
                    errors.add(where + ": two properties rename to the same target: " + newName);
                }
                if (oldName.equals(newName)) {
                    errors.add(where + ": property renames to itself: " + oldName);
                }
            }
        }
        // values: prop -> (oldValue -> newValue)
        if (props.values() != null) {
            for (Map.Entry<String, Map<String, String>> pe : props.values().entrySet()) {
                String propName = pe.getKey();
                if (!MigrationPackSchema.isPropertyNameSyntax(propName)) {
                    errors.add(where + ": values property is not a valid property name: " + propName);
                    continue;
                }
                if (target.property(propName) == null) {
                    errors.add(where + ": values property does not exist on target: " + propName);
                    continue;
                }
                for (Map.Entry<String, String> ve : pe.getValue().entrySet()) {
                    if (target.tagForValue(propName, ve.getValue()) == null) {
                        errors.add(where + ": value mapping for " + propName + " uses a value the target property does not accept: "
                                + ve.getKey() + " -> " + ve.getValue());
                    }
                }
            }
        }
        // defaults
        if (props.defaults() != null) {
            for (Map.Entry<String, Object> e : props.defaults().entrySet()) {
                String propName = e.getKey();
                if (!MigrationPackSchema.isPropertyNameSyntax(propName)) {
                    errors.add(where + ": defaults property is not a valid property name: " + propName);
                    continue;
                }
                if (target.property(propName) == null) {
                    errors.add(where + ": defaults property does not exist on target: " + propName);
                    continue;
                }
                String s = e.getValue() == null ? "" : String.valueOf(e.getValue());
                if (target.tagForValue(propName, s) == null) {
                    errors.add(where + ": default value for " + propName + " is not accepted by the target property: " + e.getValue());
                }
            }
        }
        // remove
        if (props.remove() != null) {
            for (String r : props.remove()) {
                if (!MigrationPackSchema.isPropertyNameSyntax(r)) {
                    errors.add(where + ": remove entry is not a valid property name: " + r);
                }
            }
        }
    }

}
