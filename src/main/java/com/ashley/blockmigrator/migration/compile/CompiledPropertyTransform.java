package com.ashley.blockmigrator.migration.compile;

import com.ashley.blockmigrator.migration.pack.MigrationPackSchema.RawProperties;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import com.ashley.blockmigrator.migration.state.BlockStateTag.Property;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.nbt.Tag;

/**
 * Immutable, precompiled property transformation for one rule. Built once during compilation
 * (all target-side validation already done) so the runtime only performs map lookups.
 *
 * <p>Runtime algorithm, for each property of the old serialized state:
 *
 * <ol>
 *   <li>{@code remove} — dropped.
 *   <li>{@code rename} — the property is considered under its target name.
 *   <li>{@code values} — if an explicit old-value → new-value mapping exists for the (target-named)
 *       property, the mapped value is used.
 *   <li>automatic compatible preservation — if the target block has the property and the value is
 *       legal for it, the property is kept; otherwise it is dropped (it would be ignored by the
 *       vanilla codec anyway, but dropping keeps the serialized state clean).
 * </ol>
 *
 * Afterwards {@code defaults} are applied for properties the old state did not carry.
 */
public final class CompiledPropertyTransform {
    private static final CompiledPropertyTransform AUTO_PRESERVE_ONLY =
            new CompiledPropertyTransform(true, Map.of(), Map.of(), Map.of(), Set.of());

    private final boolean autoPreserve;
    private final Map<String, String> rename; // oldName -> targetName
    private final Map<String, Map<String, Tag>> valueMaps; // targetPropName -> (oldValueString -> newTag)
    private final Map<String, Tag> defaults; // propName -> tag
    private final Set<String> removed;

    private CompiledPropertyTransform(
            boolean autoPreserve,
            Map<String, String> rename,
            Map<String, Map<String, Tag>> valueMaps,
            Map<String, Tag> defaults,
            Set<String> removed) {
        this.autoPreserve = autoPreserve;
        this.rename = rename;
        this.valueMaps = valueMaps;
        this.defaults = defaults;
        this.removed = removed;
    }

    /** Compiles a raw spec against the target. Assumes the validator already checked it. */
    public static CompiledPropertyTransform compile(RawProperties raw, TargetStateMetadata target) {
        if (raw == null) {
            return AUTO_PRESERVE_ONLY;
        }
        Map<String, String> rename = Map.copyOf(raw.rename());
        Map<String, Map<String, Tag>> valueMaps = new HashMap<>();
        for (Map.Entry<String, Map<String, String>> e : raw.values().entrySet()) {
            Map<String, Tag> vm = new HashMap<>();
            for (Map.Entry<String, String> ie : e.getValue().entrySet()) {
                Tag t = target.tagForValue(e.getKey(), ie.getValue());
                if (t != null) {
                    vm.put(ie.getKey(), t);
                }
            }
            if (!vm.isEmpty()) {
                valueMaps.put(e.getKey(), Map.copyOf(vm));
            }
        }
        Map<String, Tag> defaults = new HashMap<>();
        for (Map.Entry<String, Object> e : raw.defaults().entrySet()) {
            Tag t = tagFromJava(e.getValue(), target, e.getKey());
            if (t != null) {
                defaults.put(e.getKey(), t);
            }
        }
        return new CompiledPropertyTransform(
                raw.autoPreserveEffective(),
                rename,
                Map.copyOf(valueMaps),
                Map.copyOf(defaults),
                Set.copyOf(raw.remove()));
    }

    /** Converts a JSON default value (String/Double/Boolean) into the target property's NBT tag. */
    private static Tag tagFromJava(Object value, TargetStateMetadata target, String propName) {
        if (value == null) {
            return null;
        }
        String s = value instanceof Boolean b ? String.valueOf(b) : value.toString();
        return target.tagForValue(propName, s);
    }

    public boolean autoPreserve() {
        return autoPreserve;
    }

    public boolean hasExplicitWork() {
        return !rename.isEmpty() || !valueMaps.isEmpty() || !defaults.isEmpty() || !removed.isEmpty();
    }

    /**
     * Applies the transform. The result always carries the target id. Never mutates the input.
     *
     * @param droppedOut optional scratch counter (index 0 = properties dropped), may be null
     */
    public BlockStateTag apply(BlockStateTag source, TargetStateMetadata target, int[] droppedOut) {
        List<Property> out = new ArrayList<>(source.properties().size() + defaults.size());
        for (Property p : source.properties()) {
            String name = p.name();
            if (removed.contains(name)) {
                incDropped(droppedOut);
                continue;
            }
            String targetName = rename.getOrDefault(name, name);
            boolean explicitlyRenamed = rename.containsKey(name);
            Tag value = p.value();
            boolean valueMapped = false;
            Map<String, Tag> vm = valueMaps.get(targetName);
            if (vm != null) {
                String valueStr = TargetStateMetadata.tagToString(value);
                if (valueStr != null) {
                    Tag mapped = vm.get(valueStr);
                    if (mapped != null) {
                        value = mapped;
                        valueMapped = true;
                    }
                }
            }
            boolean keep = explicitlyRenamed || valueMapped ? target.isValid(targetName, value)
                    : autoPreserve && target.isValid(targetName, value);
            if (keep && !outContains(out, targetName)) {
                out.add(new Property(targetName, target.tagForValue(targetName, TargetStateMetadata.tagToString(value))));
            } else {
                incDropped(droppedOut);
            }
        }
        for (Map.Entry<String, Tag> d : defaults.entrySet()) {
            if (!outContains(out, d.getKey())) {
                out.add(new Property(d.getKey(), d.getValue()));
            }
        }
        out.sort(Comparator.comparing(Property::name));
        return source.withIdAndProperties(target.id(), List.copyOf(out));
    }

    private static boolean outContains(List<Property> out, String name) {
        for (Property p : out) {
            if (p.name().equals(name)) {
                return true;
            }
        }
        return false;
    }

    private static void incDropped(int[] droppedOut) {
        if (droppedOut != null) {
            droppedOut[0]++;
        }
    }

    @Override
    public String toString() {
        return "CompiledPropertyTransform[autoPreserve=" + autoPreserve
                + ", rename=" + rename
                + ", values=" + valueMaps
                + ", defaults=" + defaults
                + ", removed=" + removed + "]";
    }
}
