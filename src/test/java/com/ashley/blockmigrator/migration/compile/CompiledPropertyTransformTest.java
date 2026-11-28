package com.ashley.blockmigrator.migration.compile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ashley.blockmigrator.TestSupport;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema.RawProperties;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Property-transform tests against real vanilla block state definitions (oak_door: facing, half,
 * open, hinge). Requires the registry bootstrap.
 */
class CompiledPropertyTransformTest {
    private static TargetStateMetadata door;

    @BeforeAll
    static void setup() {
        TestSupport.ensureBootstrapped();
        door = TargetStateMetadata.of(ResourceLocation.parse("minecraft:oak_door"));
    }

    private static BlockStateTag source(String... props) {
        Map<String, Tag> map = new java.util.LinkedHashMap<>();
        for (int i = 0; i < props.length; i += 2) {
            map.put(props[i], StringTag.valueOf(props[i + 1]));
        }
        return BlockStateTag.of("chipped:legacy_door", map);
    }

    private static RawProperties props(Boolean auto, Map<String, String> rename, Map<String, Map<String, String>> values,
            Map<String, Object> defaults, List<String> remove) {
        return new RawProperties(auto, rename, values, defaults, remove);
    }

    @Test
    void autoPreserveKeepsCompatibleProperties() {
        CompiledPropertyTransform t = CompiledPropertyTransform.compile(null, door); // null => auto-preserve only
        BlockStateTag out = t.apply(source("facing", "north", "open", "false"), door, null);
        assertEquals("minecraft:oak_door", out.id());
        assertEquals("north", out.propertyValue("facing"));
        assertEquals("false", out.propertyValue("open"));
        assertTrue(t.autoPreserve());
        assertFalse(t.hasExplicitWork());
    }

    @Test
    void invalidValueOnTargetIsDropped() {
        CompiledPropertyTransform t = CompiledPropertyTransform.compile(null, door);
        int[] dropped = new int[1];
        BlockStateTag out = t.apply(source("facing", "north", "bogus", "1"), door, dropped);
        assertEquals("north", out.propertyValue("facing"));
        assertFalse(out.hasProperty("bogus"));
        assertEquals(1, dropped[0]);
        // a known property with an illegal value is also dropped
        int[] dropped2 = new int[1];
        BlockStateTag out2 = t.apply(source("facing", "nowhere"), door, dropped2);
        assertFalse(out2.hasProperty("facing"));
        assertEquals(1, dropped2[0]);
    }

    @Test
    void renameMovesPropertyToTargetName() {
        RawProperties raw = props(null, Map.of("legacy_dir", "facing"), Map.of(), Map.of(), List.of());
        CompiledPropertyTransform t = CompiledPropertyTransform.compile(raw, door);
        BlockStateTag out = t.apply(source("legacy_dir", "east"), door, null);
        assertEquals("east", out.propertyValue("facing"));
        assertFalse(out.hasProperty("legacy_dir"));
    }

    @Test
    void valueMapRewritesValues() {
        RawProperties raw = props(null, Map.of(), Map.of("facing", Map.of("west", "north")), Map.of(), List.of());
        CompiledPropertyTransform t = CompiledPropertyTransform.compile(raw, door);
        BlockStateTag out = t.apply(source("facing", "west"), door, null);
        assertEquals("north", out.propertyValue("facing"));
        // unmapped values pass through when legal
        BlockStateTag out2 = t.apply(source("facing", "east"), door, null);
        assertEquals("east", out2.propertyValue("facing"));
    }

    @Test
    void removeDropsProperty() {
        RawProperties raw = props(null, Map.of(), Map.of(), Map.of(), List.of("facing"));
        CompiledPropertyTransform t = CompiledPropertyTransform.compile(raw, door);
        BlockStateTag out = t.apply(source("facing", "north", "open", "true"), door, null);
        assertFalse(out.hasProperty("facing"));
        assertEquals("true", out.propertyValue("open"));
    }

    @Test
    void defaultsFillMissingProperties() {
        RawProperties raw = props(null, Map.of(), Map.of(), Map.of("open", "true"), List.of());
        CompiledPropertyTransform t = CompiledPropertyTransform.compile(raw, door);
        BlockStateTag out = t.apply(source("facing", "south"), door, null);
        assertEquals("true", out.propertyValue("open"));
        assertEquals("south", out.propertyValue("facing"));
        // defaults never override present (legal) values
        BlockStateTag out2 = t.apply(source("facing", "south", "open", "false"), door, null);
        assertEquals("false", out2.propertyValue("open"));
    }

    @Test
    void autoPreserveOffDropsUnmappedProperties() {
        RawProperties raw = props(false, Map.of(), Map.of(), Map.of(), List.of());
        CompiledPropertyTransform t = CompiledPropertyTransform.compile(raw, door);
        BlockStateTag out = t.apply(source("facing", "north", "open", "true"), door, null);
        assertTrue(out.properties().isEmpty(), "nothing is preserved or mapped, so nothing survives");
        // explicit rename still works with autoPreserve off
        RawProperties raw2 = props(false, Map.of("legacy_open", "open"), Map.of(), Map.of(), List.of());
        CompiledPropertyTransform t2 = CompiledPropertyTransform.compile(raw2, door);
        BlockStateTag out2 = t2.apply(source("legacy_open", "true", "facing", "north"), door, null);
        assertEquals("true", out2.propertyValue("open"));
        assertFalse(out2.hasProperty("facing"), "unmapped properties are dropped when autoPreserve=false");
    }

    @Test
    void booleanDefaultsUseStringTagsAndSurviveVanillaCodec() {
        RawProperties raw = props(null, Map.of(), Map.of(), Map.of("waterlogged", "true"), List.of());
        TargetStateMetadata slab = TargetStateMetadata.of(ResourceLocation.parse("minecraft:oak_slab"));
        CompiledPropertyTransform t = CompiledPropertyTransform.compile(raw, slab);
        BlockStateTag out = t.apply(source(), slab, null);
        assertEquals("true", out.propertyValue("waterlogged"));
        assertTrue(out.properties().get(0).value() instanceof StringTag);
        var decoded = net.minecraft.world.level.block.state.BlockState.CODEC
                .parse(net.minecraft.nbt.NbtOps.INSTANCE, out.toNbt()).getOrThrow();
        assertTrue(decoded.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED));
    }

    @Test
    void renamedIntegerPropertySurvivesVanillaCodec() {
        var target = TargetStateMetadata.of(ResourceLocation.parse("minecraft:snow"));
        var raw = props(null, Map.of("half", "layers"),
                Map.of("layers", Map.of("upper", "2", "lower", "1")), Map.of(), List.of());
        var transform = CompiledPropertyTransform.compile(raw, target);
        var out = transform.apply(source("half", "upper"), target, null);
        assertEquals("2", out.toNbt().getCompound("Properties").getString("layers"));
        var decoded = net.minecraft.world.level.block.state.BlockState.CODEC
                .parse(net.minecraft.nbt.NbtOps.INSTANCE, out.toNbt()).getOrThrow();
        assertEquals(2, decoded.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.LAYERS));
    }

    @Test
    void applyNeverMutatesSource() {
        CompiledPropertyTransform t = CompiledPropertyTransform.compile(null, door);
        BlockStateTag src = source("facing", "north");
        BlockStateTag before = src;
        BlockStateTag out = t.apply(src, door, null);
        assertEquals(before, src);
        assertEquals("chipped:legacy_door", src.id());
        assertEquals("minecraft:oak_door", out.id());
    }

    @Test
    void tagToStringHandlesAllTypes() {
        assertEquals("true", TargetStateMetadata.tagToString(ByteTag.valueOf(true)));
        assertEquals("false", TargetStateMetadata.tagToString(ByteTag.valueOf((byte) 0)));
        assertEquals("42", TargetStateMetadata.tagToString(net.minecraft.nbt.IntTag.valueOf(42)));
        assertEquals("east", TargetStateMetadata.tagToString(StringTag.valueOf("east")));
    }
}
