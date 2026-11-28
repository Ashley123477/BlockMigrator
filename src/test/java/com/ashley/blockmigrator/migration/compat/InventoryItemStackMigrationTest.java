package com.ashley.blockmigrator.migration.compat;
import com.ashley.blockmigrator.TestSupport;
import net.minecraft.nbt.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.BuiltInRegistries;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
class InventoryItemStackMigrationTest {
    @BeforeAll static void boot(){TestSupport.ensureBootstrapped();}
    @Test void unknownModInventoryRetainsQuantitySlotsAndItemMetadata()throws Exception {
        var root=TagParser.parseTag("{id:'quark:variant_chest',x:1,y:2,z:3,Items:[{id:'minecraft:diamond',Count:64b,Slot:7b,tag:{display:{Name:'{\"text\":\"Keep me\"}'}}}]}");
        assertEquals(1,InventoryItemStackMigration.migrate(root));var item=root.getList("Items",10).getCompound(0);
        assertEquals(64,item.getInt("count"));assertEquals(7,item.getInt("Slot"));assertFalse(item.contains("Count"));assertTrue(item.getCompound("components").contains("minecraft:custom_name"));
        assertEquals(0,InventoryItemStackMigration.migrate(root));
    }
    @Test void fluidBlockEntityCountsAndArchivesAreUntouched()throws Exception {
        var root=TagParser.parseTag("{id:'cfm:trampoline',x:1,y:2,z:3,Count:4,fluid:{id:'minecraft:water',Count:12},'blockmigrator:legacyInventory':{id:'minecraft:diamond',Count:64b},Items:[{id:'minecraft:emerald',Count:32b,Slot:0b}]}");var before=root.copy();
        assertEquals(1,InventoryItemStackMigration.migrate(root));assertEquals(4,root.getInt("Count"));assertEquals(before.get("fluid"),root.get("fluid"));assertEquals(before.get("blockmigrator:legacyInventory"),root.get("blockmigrator:legacyInventory"));assertEquals(32,root.getList("Items",10).getCompound(0).getInt("count"));
    }
}
