package com.ashley.blockmigrator.migration.compat;

import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RetiredPipezTemplateDropTest {
    private static CompoundTag drop(String item) {
        var record=new CompoundTag();var pos=new ListTag();var blockPos=new ListTag();
        for(int i=0;i<3;i++){pos.add(DoubleTag.valueOf(i+0.5));blockPos.add(IntTag.valueOf(i));}
        record.put("pos",pos);record.put("blockPos",blockPos);
        var entity=new CompoundTag();entity.putString("id","minecraft:item");
        var stack=new CompoundTag();stack.putString("id",item);stack.putInt("count",1);
        entity.put("Item",stack);record.put("nbt",entity);return record;
    }
    @Test void removesOnlyObsoleteUpgradeAndPreservesOtherEntityPositionAndSource() {
        var original=new ListTag();original.add(drop("pipez:improved_upgrade"));original.add(drop("pipez:advanced_upgrade"));original.add(drop("minecraft:stone"));
        var before=original.copy();
        var result=TemplateEntityMigration.convert(original,null,id->id.equals("minecraft:item"),id->id.equals("minecraft:stone"));
        assertEquals(1,result.size());assertEquals(before,original);
        assertEquals(original.getCompound(2).get("pos"),result.getCompound(0).get("pos"));
        assertEquals(original.getCompound(2).get("blockPos"),result.getCompound(0).get("blockPos"));
        assertEquals("minecraft:stone",result.getCompound(0).getCompound("nbt").getCompound("Item").getString("id"));
    }
    @Test void passengersPreventRetirementRatherThanBeingLost() {
        var original=new ListTag();var record=drop("pipez:improved_upgrade");var passengers=new ListTag();
        var pig=new CompoundTag();pig.putString("id","minecraft:pig");passengers.add(pig);
        record.getCompound("nbt").put("Passengers",passengers);original.add(record);var before=original.copy();
        assertThrows(IllegalArgumentException.class,()->TemplateEntityMigration.convert(original,null,id->true,id->true));
        assertEquals(before,original);
    }
}
