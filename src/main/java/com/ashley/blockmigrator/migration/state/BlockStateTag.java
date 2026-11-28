package com.ashley.blockmigrator.migration.state;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * Canonical, immutable representation of a <em>serialized</em> block state as it appears in a
 * chunk section palette NBT entry.
 *
 * <p>A serialized block state is exactly a registry id (the {@code Name} string, e.g.
 * {@code chipped:angry_mossy_stone_bricks}) plus a set of properties whose values are stored in
 * their serialized NBT representation (string for enum values, int for integer properties, byte
 * for booleans).
 *
 * <p>Equality is defined on the full serialized state (id + canonical properties), never on the
 * id alone: {@code newmod:door[facing=north]} and {@code newmod:door[facing=south]} are distinct
 * palette entries and must remain distinct after migration.
 *
 * <p>Instances are immutable and safe to share across threads.
 */
public final class BlockStateTag {
    /** A single serialized property: name plus its NBT value (type-preserving). */
    public record Property(String name, Tag value) {
        @Override
        public String toString() {
            return name + "=" + value;
        }
    }

    public static final String NAME_KEY = "Name";
    public static final String PROPERTIES_KEY = "Properties";

    private final String id;
    private final List<Property> properties; // sorted by name, never null, may be empty

    private BlockStateTag(String id, List<Property> properties) {
        this.id = id;
        this.properties = properties;
    }

    /**
     * Creates a canonical tag. Properties are sorted by name; a property appearing more than
     * once is a malformed input and the last occurrence wins.
     */
    public static BlockStateTag of(String id, Map<String, Tag> properties) {
        Map<String, Property> sorted = new TreeMap<>();
        if (properties != null) {
            for (Map.Entry<String, Tag> e : properties.entrySet()) {
                sorted.put(e.getKey(), new Property(e.getKey(), e.getValue()));
            }
        }
        List<Property> list = new ArrayList<>(sorted.size());
        for (Property p : sorted.values()) {
            list.add(p);
        }
        return new BlockStateTag(id, Collections.unmodifiableList(list));
    }

    /** Creates a tag with no properties (the default state of a block). */
    public static BlockStateTag ofId(String id) {
        return new BlockStateTag(id, List.of());
    }

    /** Parses a serialized palette entry compound ({@code Name} + optional {@code Properties}). */
    public static BlockStateTag fromNbt(CompoundTag entry) {
        String name = entry.getString(NAME_KEY);
        Map<String, Tag> props = new LinkedHashMap<>();
        if (entry.contains(PROPERTIES_KEY, Tag.TAG_COMPOUND)) {
            CompoundTag p = entry.getCompound(PROPERTIES_KEY);
            for (String key : p.getAllKeys()) {
                props.put(key, p.get(key));
            }
        }
        return of(name, props);
    }

    /** Serializes this tag back into a palette entry compound, preserving value tag types. */
    public CompoundTag toNbt() {
        CompoundTag out = new CompoundTag();
        out.putString(NAME_KEY, id);
        if (!properties.isEmpty()) {
            CompoundTag p = new CompoundTag();
            for (Property prop : properties) {
                p.put(prop.name(), prop.value());
            }
            out.put(PROPERTIES_KEY, p);
        }
        return out;
    }

    public String id() {
        return id;
    }

    /** Properties sorted by name; empty list when the state has none. */
    public List<Property> properties() {
        return properties;
    }

    /**
     * Serialized string value of a property, or null when absent. Uses the canonical string
     * form (boolean properties serialize to "true"/"false", ints to their decimal form, enum
     * values to their names) — the same convention used for "when" condition matching.
     */
    public String propertyValue(String name) {
        for (Property p : properties) {
            if (p.name().equals(name)) {
                return com.ashley.blockmigrator.migration.compile.TargetStateMetadata.tagToString(p.value());
            }
        }
        return null;
    }

    public boolean hasProperty(String name) {
        for (Property p : properties) {
            if (p.name().equals(name)) {
                return true;
            }
        }
        return false;
    }

    /** The namespace of the id (the part before {@code ':'}); "" when the id has none. */
    public String namespace() {
        int i = id.indexOf(':');
        return i < 0 ? "" : id.substring(0, i);
    }

    /** A copy of the tag with the given id and (sorted) property list. */
    public BlockStateTag withIdAndProperties(String newId, List<Property> newProperties) {
        return new BlockStateTag(newId, newProperties);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof BlockStateTag other)) {
            return false;
        }
        return id.equals(other.id) && properties.equals(other.properties);
    }

    @Override
    public int hashCode() {
        // List.hashCode and Tag.hashCode are both deterministic and value-based.
        return 31 * id.hashCode() + properties.hashCode();
    }

    @Override
    public String toString() {
        if (properties.isEmpty()) {
            return id;
        }
        StringBuilder sb = new StringBuilder(id).append('[');
        for (int i = 0; i < properties.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(properties.get(i));
        }
        return sb.append(']').toString();
    }

    /**
     * Deterministic comparator for stable ordering (used in tests and reports). Orders by id,
     * then by property name, then by the canonical string form of the value (tags whose value
     * has no string form fall back to their toString form).
     */
    public static int compare(BlockStateTag a, BlockStateTag b) {
        int c = a.id.compareTo(b.id);
        if (c != 0) {
            return c;
        }
        int n = Math.min(a.properties.size(), b.properties.size());
        for (int i = 0; i < n; i++) {
            c = a.properties.get(i).name().compareTo(b.properties.get(i).name());
            if (c != 0) {
                return c;
            }
            c = valueKey(a.properties.get(i).value()).compareTo(valueKey(b.properties.get(i).value()));
            if (c != 0) {
                return c;
            }
        }
        return a.properties.size() - b.properties.size();
    }

    private static String valueKey(Tag tag) {
        String s = com.ashley.blockmigrator.migration.compile.TargetStateMetadata.tagToString(tag);
        return s == null ? tag.toString() : s;
    }

    /** Convenience: canonical string form, e.g. {@code chipped:door[facing=north,open=false]}. */
    public String canonicalString() {
        return toString();
    }
}
