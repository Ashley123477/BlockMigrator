package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.TestSupport;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MineGeneratorRecoveryTest {
    @BeforeAll static void setup(){TestSupport.ensureBootstrapped();}
    @Test void tconstructRefillStacksBecomeStoneWithIdenticalAmountsAndSlots() throws Exception {
        var cobalt=CrimeAdditionsMigrationTest.pack("city_cobalt_to_stone").pack().rules().getFirst();
        assertEquals("tconstruct:cobalt_ore",cobalt.from());assertEquals("minecraft:stone",cobalt.to());
        var generator=CityPreservationTest.entity("calemicrime:mine_generator");var items=new ListTag();
        items.add(CityPreservationTest.item("tconstruct:earth_congealed_slime",2,10));
        items.add(CityPreservationTest.item("tconstruct:sky_congealed_slime",64,3));
        items.add(CityPreservationTest.item("tconstruct:cobalt_ore",1,22));
        items.add(CityPreservationTest.item("minecraft:diamond_ore",8,23));generator.put("Items",items);
        RecoveryInventoryMigration.inventory(generator,null,false);
        var result=generator.getList("Items",10);
        for(int i=0;i<4;i++) {
            assertEquals(i<3?"minecraft:stone":"minecraft:diamond_ore",result.getCompound(i).getString("id"));
            assertEquals(items.getCompound(i).getInt("Count"),result.getCompound(i).getInt("count"));
            assertEquals(items.getCompound(i).getInt("Slot"),result.getCompound(i).getInt("Slot"));
        }
        var once=generator.copy();RecoveryInventoryMigration.inventory(generator,null,false);assertEquals(once,generator);
    }
    @Test void ordinaryInventoriesKeepTconstructItems() {
        for(String id:new String[]{"minecraft:chest","cfm:cabinet","alcocraft:keg_entity"}) {
            var entity=CityPreservationTest.entity(id);var items=new ListTag();items.add(CityPreservationTest.item("tconstruct:cobalt_ore",7,2));entity.put("Items",items);
            RecoveryInventoryMigration.inventory(entity,null,false);
            assertEquals("tconstruct:cobalt_ore",entity.getList("Items",10).getCompound(0).getString("id"));
            assertEquals(7,entity.getList("Items",10).getCompound(0).getInt("count"));
        }
    }
}
