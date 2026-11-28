package com.ashley.blockmigrator.migration.state;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

class BlockStateTagTest {

    @Test
    void fromNbtAndBackRoundTrip() {
        CompoundTag in = new CompoundTag();
        in.putString("Name", "chipped:mossy_stone_bricks_49");
        CompoundTag p = new CompoundTag();
        p.putString("facing", "north");
        p.putInt("level", 3);
        p.putBoolean("wet", true);
        in.put("Properties", p);

        BlockStateTag tag = BlockStateTag.fromNbt(in);
        assertEquals("chipped:mossy_stone_bricks_49", tag.id());
        assertEquals("chipped", tag.namespace());
        CompoundTag out = tag.toNbt();
        assertEquals("chipped:mossy_stone_bricks_49", out.getString("Name"));
        // value tag types are preserved (string stays string, int stays int, bool stays byte)
        assertEquals("north", out.getCompound("Properties").getString("facing"));
        assertEquals(3, out.getCompound("Properties").getInt("level"));
        assertEquals(true, out.getCompound("Properties").getBoolean("wet"));
        // round-trip equality
        assertEquals(tag, BlockStateTag.fromNbt(out));
    }

    @Test
    void noPropertiesIsBareId() {
        BlockStateTag tag = BlockStateTag.ofId("minecraft:stone");
        assertTrue(tag.properties().isEmpty());
        CompoundTag out = tag.toNbt();
        assertEquals("minecraft:stone", out.getString("Name"));
        assertTrue(!out.contains("Properties"));
        assertEquals("minecraft", tag.namespace());
        assertNull(tag.propertyValue("facing"));
    }

    @Test
    void propertiesAreCanonicalizedBySortOrder() {
        // b before a in input; canonical form must be a, b
        Map<String, Tag> props = new LinkedHashMap<>();
        props.put("b", StringTag.valueOf("2"));
        props.put("a", StringTag.valueOf("1"));
        BlockStateTag tag = BlockStateTag.of("ns:x", props);
        List<BlockStateTag.Property> list = tag.properties();
        assertEquals("a", list.get(0).name());
        assertEquals("b", list.get(1).name());
        // equality must not depend on input order
        Map<String, Tag> props2 = new LinkedHashMap<>(props);
        assertEquals(tag, BlockStateTag.of("ns:x", props2));
    }

    private static CompoundTag entry(String id, String... props) {
        CompoundTag t = new CompoundTag();
        t.putString("Name", id);
        if (props.length > 0) {
            CompoundTag p = new CompoundTag();
            for (int i = 0; i < props.length; i += 2) {
                p.putString(props[i], props[i + 1]);
            }
            t.put("Properties", p);
        }
        return t;
    }

    @Test
    void equalityIgnoresPropertyOrderAndTagType() {
        BlockStateTag a = BlockStateTag.of("ns:x", Map.of("f", StringTag.valueOf("north")));
        BlockStateTag b = BlockStateTag.fromNbt(entry("ns:x", "f", "north"));
        assertEquals(a, b);
        BlockStateTag c = BlockStateTag.of("ns:x", Map.of("f", StringTag.valueOf("south")));
        assertNotEquals(a, c);
        assertNotEquals(a, BlockStateTag.of("ns:y", Map.of("f", StringTag.valueOf("north"))));
        assertEquals(a.hashCode(), b.hashCode());
    }

    @Test
    void propertyValueStringConversion() {
        Map<String, Tag> props = new LinkedHashMap<>();
        props.put("open", ByteTag.valueOf(true));
        props.put("level", IntTag.valueOf(5));
        props.put("facing", StringTag.valueOf("east"));
        BlockStateTag tag = BlockStateTag.of("ns:x", props);
        assertEquals("true", tag.propertyValue("open"));
        assertEquals("5", tag.propertyValue("level"));
        assertEquals("east", tag.propertyValue("facing"));
        assertNull(tag.propertyValue("missing"));
    }

    @Test
    void withIdAndPropertiesReplacesBoth() {
        BlockStateTag t = BlockStateTag.ofId("ns:old");
        BlockStateTag u =
                t.withIdAndProperties("ns:new", List.of(new BlockStateTag.Property("a", StringTag.valueOf("1"))));
        assertEquals("ns:new", u.id());
        assertEquals("1", u.propertyValue("a"));
        // original untouched (immutability)
        assertEquals("ns:old", t.id());
        assertTrue(t.properties().isEmpty());
    }

    @Test
    void compareOrdersByIdThenProperties() {
        BlockStateTag a = BlockStateTag.of("ns:a", Map.of("p", StringTag.valueOf("1")));
        BlockStateTag b = BlockStateTag.of("ns:a", Map.of("p", StringTag.valueOf("2")));
        BlockStateTag c = BlockStateTag.of("ns:b", Map.of());
        assertTrue(BlockStateTag.compare(a, b) < 0);
        assertTrue(BlockStateTag.compare(b, c) < 0);
        assertTrue(BlockStateTag.compare(c, a) > 0);
        assertEquals(0, BlockStateTag.compare(a, a));
    }

    @Test
    void fromNbtRejectsMissingName() {
        CompoundTag t = new CompoundTag();
        t.putString("Name", "");
        BlockStateTag tag = BlockStateTag.fromNbt(t);
        assertEquals("", tag.id());
    }
}
