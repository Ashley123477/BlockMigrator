package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.TestSupport;
import com.ashley.blockmigrator.migration.compile.CompiledPropertyTransform;
import com.ashley.blockmigrator.migration.compile.TargetStateMetadata;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class IronChestMigrationTest {
    @BeforeAll static void setup(){TestSupport.ensureBootstrapped();}
    @Test void allSlotsAndComponentsSurviveDiamondChestConversion() {
        var chest=CityPreservationTest.entity("ironchest:diamond_chest");var items=new ListTag();
        for(int i=0;i<108;i++)items.add(CityPreservationTest.item("minecraft:diamond",i%64+1,i));
        var shears=CityPreservationTest.item("minecraft:shears",1,107);var tag=new CompoundTag();tag.putInt("Damage",17);shears.put("tag",tag);items.set(107,shears);
        chest.put("Items",items);chest.putString("CustomName","{\"text\":\"Warehouse\"}");var original=chest.copy();
        var out=IronChestMigration.convert(chest,"sophisticatedstorage:chest");
        assertEquals(original,chest);assertFalse(out.contains("Items"));
        assertEquals("sophisticatedstorage:chest",out.getString("id"));assertEquals(chest.getString("CustomName"),out.getString("displayName"));
        var wrapper=out.getCompound("storageWrapper");assertEquals(108,wrapper.getInt("numberOfInventorySlots"));
        var inventory=wrapper.getCompound("contents").getCompound("inventory");assertFalse(inventory.contains("Size"));
        var modern=inventory.getList("Items",10);assertEquals(108,modern.size());
        for(int i=0;i<107;i++){assertEquals(i,modern.getCompound(i).getInt("Slot"));assertEquals(i%64+1,modern.getCompound(i).getInt("count"));}
        assertEquals(17,modern.getCompound(107).getCompound("components").getInt("minecraft:damage"));
    }
    @Test void invalidInventoriesAreRejectedBeforeAnyMutation() {
        for(int slot:new int[]{-1,54}) {
            var source=CityPreservationTest.entity("ironchest:iron_chest");var items=new ListTag();items.add(CityPreservationTest.item("minecraft:diamond",1,slot));source.put("Items",items);
            var copy=source.copy();assertThrows(IllegalArgumentException.class,()->IronChestMigration.convert(source,"sophisticatedstorage:chest"));assertEquals(copy,source);
        }
        var source=CityPreservationTest.entity("ironchest:copper_chest");source.putString("LootTable","minecraft:chests/simple_dungeon");
        assertThrows(IllegalArgumentException.class,()->IronChestMigration.convert(source,"sophisticatedstorage:chest"));
    }
    @Test void persistentCherryLeavesOverrideEveryOldDecayState() throws Exception {
        var raw=MigrationPackSchema.parse(new StringReader(Files.readString(Path.of("src/main/resources/migrations/approved_leaves_and_ore_retirements.json"))),"test");
        var pack=raw.pack().pack();var rule=pack.rules().getFirst();
        var target=TargetStateMetadata.of("minecraft:cherry_leaves",Blocks.CHERRY_LEAVES);
        var transform=CompiledPropertyTransform.compile(rule.properties(),target);
        for(String persistent:new String[]{"true","false"})for(int distance=1;distance<=7;distance++)for(String wet:new String[]{"true","false"}) {
            var old=BlockStateTag.of(rule.from(),Map.of("persistent",StringTag.valueOf(persistent),"distance",StringTag.valueOf(""+distance),"waterlogged",StringTag.valueOf(wet)));
            var out=transform.apply(old,target,null);assertEquals("true",out.propertyValue("persistent"));assertEquals("7",out.propertyValue("distance"));assertEquals(wet,out.propertyValue("waterlogged"));
        }
    }
}
