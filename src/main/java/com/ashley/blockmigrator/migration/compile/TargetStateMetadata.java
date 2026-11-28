package com.ashley.blockmigrator.migration.compile;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;

/**
 * Immutable, precomputed metadata about a rule's target block, built once during pack
 * compilation so the chunk-loading hot path never inspects registries or state definitions.
 *
 * <p>What is precomputed:
 *
 * <ul>
 *   <li>the target {@link Block} (existence validated at compile time),
 *   <li>its state definition's properties by name,
 *   <li>the default state (used as a sanity anchor and for fallback states).
 * </ul>
 *
 * <p>Per-value validity checks ({@link #isValid(String, Tag)}) are cheap string lookups against
 * the target property's possible values and are safe to call on the hot path.
 */
public final class TargetStateMetadata {
    private final String id;
    private final Block block;
    private final BlockState defaultState;
    private final Map<String, Property<?>> properties;
    private final Map<String, PropertyValueSet> valueSets;

    private TargetStateMetadata(String id, Block block, BlockState defaultState, Map<String, Property<?>> properties) {
        this.id = id;
        this.block = block;
        this.defaultState = defaultState;
        this.properties = properties;
        Map<String, PropertyValueSet> vs = new java.util.HashMap<>();
        for (Map.Entry<String, Property<?>> e : properties.entrySet()) {
            vs.put(e.getKey(), PropertyValueSet.of(e.getValue()));
        }
        this.valueSets = Map.copyOf(vs);
    }

    /**
     * Builds metadata for a target that is known to exist.
     *
     * @throws IllegalArgumentException when the id does not resolve to a registered block
     */
    public static TargetStateMetadata of(ResourceLocation id) {
        Block block = BuiltInRegistries.BLOCK.getOptional(id).orElse(null);
        if (block == null) {
            throw new IllegalArgumentException("block does not exist in the registry: " + id);
        }
        return of(id.toString(), block);
    }

    public static TargetStateMetadata of(String idString, Block block) {
        Map<String, Property<?>> props = new java.util.TreeMap<>();
        StateDefinition<Block, BlockState> def = block.getStateDefinition();
        for (Property<?> p : def.getProperties()) {
            props.put(p.getName(), p);
        }
        return new TargetStateMetadata(idString, block, block.defaultBlockState(), Map.copyOf(props));
    }

    public String id() {
        return id;
    }

    public Block block() {
        return block;
    }

    public BlockState defaultState() {
        return defaultState;
    }

    public Map<String, Property<?>> properties() {
        return properties;
    }

    public boolean hasProperty(String name) {
        return properties.containsKey(name);
    }

    public Property<?> property(String name) {
        return properties.get(name);
    }

    /**
     * Whether {@code value} is a legal serialized value for the named property of this target
     * block. A null value (absent) is always valid (properties are optional when decoding).
     */
    public boolean isValid(String name, Tag value) {
        Property<?> p = properties.get(name);
        if (p == null) {
            return false;
        }
        return valueSets.get(name).isValid(value);
    }

    /**
     * Builds the serialized NBT value for the given property and canonical string value, or null
     * when the property is unknown or the value is illegal for the target.
     */
    public Tag tagForValue(String name, String valueString) {
        Property<?> p = properties.get(name);
        if (p == null) {
            return null;
        }
        return valueSets.get(name).tagFor(valueString);
    }

    /** The set of legal serialized values of one property, precomputed at compile time. */
    private static final class PropertyValueSet {
        private final java.util.Set<String> canonical;
        private final Property<?> property;

        private PropertyValueSet(Property<?> property) {
            this.property = property;
            java.util.Set<String> s = new java.util.HashSet<>();
            for (Object v : property.getPossibleValues()) {
                s.add(valueName(property, v));
            }
            this.canonical = java.util.Collections.unmodifiableSet(s);
        }

        // Property.getName(T) cannot be invoked through a wildcard; the raw-type call is
        // behaviorally safe (getName only formats the value).
        @SuppressWarnings({"unchecked", "rawtypes"})
        private static String valueName(Property<?> property, Object v) {
            return ((Property) property).getName((Comparable) v);
        }

        static PropertyValueSet of(Property<?> property) {
            return new PropertyValueSet(property);
        }

        boolean isValid(Tag tag) {
            String s = tagToString(tag);
            return s != null && canonical.contains(s);
        }

        Tag tagFor(String valueString) {
            if (!canonical.contains(valueString)) {
                return null;
            }
            // Block-state Properties use strings, including booleans and integers.
            // Numeric NBT here makes the vanilla codec fall back to the default state.
            return StringTag.valueOf(valueString);
        }
    }

    /** Canonical string form; tolerates numeric tags written by older migrator builds. */
    public static String tagToString(Tag tag) {
        if (tag instanceof ByteTag b) {
            return String.valueOf(b.getAsByte() != 0);
        }
        if (tag instanceof IntTag i) {
            return String.valueOf(i.getAsInt());
        }
        if (tag instanceof StringTag s) {
            return s.getAsString();
        }
        return null;
    }
}
