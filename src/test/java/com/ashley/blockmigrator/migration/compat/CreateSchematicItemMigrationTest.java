package com.ashley.blockmigrator.migration.compat;

import static org.junit.jupiter.api.Assertions.*;
import net.minecraft.nbt.TagParser;
import net.minecraft.nbt.NbtOps;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.Mirror;
import org.junit.jupiter.api.Test;

class CreateSchematicItemMigrationTest {
    @Test void logPayloadDecodesUsingNativeCodecsAndSurvivesRepeatedMigration() throws Exception {
        var item = TagParser.parseTag("{id:'create:schematic',count:1,components:{'create:schematic_anchor':{X:-446,Y:63,Z:802},'create:schematic_mirror':'NONE','create:schematic_rotation':'CLOCKWISE_90','create:schematic_file':'city.nbt'}}");
        assertTrue(CreateSchematicItemMigration.fix(item));
        var c = item.getCompound("components");
        assertEquals(new BlockPos(-446,63,802), BlockPos.CODEC.parse(NbtOps.INSTANCE,c.get("create:schematic_anchor")).getOrThrow());
        assertEquals(Rotation.CLOCKWISE_90, Rotation.CODEC.parse(NbtOps.INSTANCE,c.get("create:schematic_rotation")).getOrThrow());
        assertEquals(Mirror.NONE, Mirror.CODEC.parse(NbtOps.INSTANCE,c.get("create:schematic_mirror")).getOrThrow());
        assertEquals("city.nbt", c.getString("create:schematic_file"));
        assertFalse(CreateSchematicItemMigration.fix(item));
        var nested = TagParser.parseTag("{Items:[{id:'create:schematic',count:1,components:{'create:schematic_rotation':'CLOCKWISE_180'}}]}");
        assertTrue(ApprovedItemMigration.migrate(nested,id->true,id->true).changed());
        assertEquals(Rotation.CLOCKWISE_180, Rotation.CODEC.parse(NbtOps.INSTANCE,nested.getList("Items",10).getCompound(0).getCompound("components").get("create:schematic_rotation")).getOrThrow());
    }
    @Test void MalformedAndUnrelatedValuesArePreserved() throws Exception {
        var item = TagParser.parseTag("{id:'create:schematic',count:1,components:{'create:schematic_anchor':{X:1,Y:2},'create:schematic_rotation':'BROKEN'}}");
        var before = item.copy();
        assertFalse(CreateSchematicItemMigration.fix(item));
        assertEquals(before,item);
        item.putString("id","minecraft:paper");
        assertFalse(CreateSchematicItemMigration.fix(item));
    }
}
