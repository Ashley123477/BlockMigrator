package com.ashley.blockmigrator.migration.compat;
import com.ashley.blockmigrator.TestSupport;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
class FantasyFurnitureInventoryMigrationTest {
    @BeforeAll static void boot(){TestSupport.ensureBootstrapped();}
    @Test void inventoryMovesToNativeComponentWithSlotsAndExactArchive() {
        CompoundTag entity=new CompoundTag(),apex=new CompoundTag(),inventory=new CompoundTag(),stack=new CompoundTag();
        stack.putString("id","minecraft:diamond");stack.putByte("Count",(byte)17);stack.putByte("Slot",(byte)8);ListTag items=new ListTag();items.add(stack);inventory.put("Items",items);inventory.putInt("Size",27);apex.put("Inventory",inventory);apex.putString("UnknownControl","keep");entity.put("ApexData",apex);
        FantasyFurnitureInventoryMigration.convert(entity,"fantasyfurniture:counter");
        var restored=entity.getCompound("Components").getCompound("fantasyfurniture:inventory").getList("Items",10).getCompound(0);
        assertEquals(17,restored.getInt("count"));assertEquals(8,restored.getInt("Slot"));assertEquals(inventory,entity.get("blockmigrator:legacyFantasyInventory"));assertEquals("keep",entity.getCompound("ApexData").getString("UnknownControl"));
        var once=entity.copy();FantasyFurnitureInventoryMigration.convert(entity,"fantasyfurniture:counter");assertEquals(once,entity);
    }
    @Test void conflictingNativeInventoryRejectsWithoutMutatingOriginal() {
        CompoundTag entity=new CompoundTag(),apex=new CompoundTag(),components=new CompoundTag();apex.put("Inventory",new CompoundTag());components.putString("fantasyfurniture:inventory","unexpected");entity.put("ApexData",apex);entity.put("Components",components);var before=entity.copy();
        assertThrows(IllegalArgumentException.class,()->FantasyFurnitureInventoryMigration.convert(entity,"fantasyfurniture:counter"));assertEquals(before,entity);
    }
    @Test void furnacePreservesSlotsProgressRecipesAndOriginalControlData() {
        for(String target:java.util.List.of("fantasyfurniture_nordic:furnace","fantasyfurniture_nordic:oven","fantasyfurniture_dunmer:cooking_spit")) {
            var entity=new CompoundTag();var apex=new CompoundTag();var inventory=new CompoundTag();var stack=new CompoundTag();
            stack.putString("id","minecraft:iron_ore");stack.putByte("Count",(byte)7);stack.putByte("Slot",(byte)0);
            var items=new ListTag();items.add(stack);inventory.putInt("Size",3);inventory.put("Items",items);apex.put("Inventory",inventory);
            apex.putInt("BurnTime",80);apex.putInt("SmeltTime",23);apex.putInt("TotalSmeltTime",200);
            var recipes=new CompoundTag();recipes.putInt("minecraft:iron_ingot_from_smelting_iron_ore",4);apex.put("RecipesUsed",recipes);
            entity.put("ApexData",apex);var original=apex.copy();FantasyFurnitureInventoryMigration.convert(entity,target);
            var converted=entity.getCompound("Components").getCompound("fantasyfurniture:furnace/smelting");
            assertEquals(80,converted.getInt("BurnTime"));assertEquals(23,converted.getInt("CookTime"));assertEquals(200,converted.getInt("CookTimeTotal"));
            assertEquals(recipes,converted.getCompound("RecipesUsed"));assertEquals(7,converted.getList("Items",10).getCompound(0).getInt("count"));
            assertEquals(original,entity.getCompound("blockmigrator:legacyFantasyFurnace"));assertFalse(entity.contains("ApexData"));
            var once=entity.copy();FantasyFurnitureInventoryMigration.convert(entity,target);assertEquals(once,entity);
        }
    }
    @Test void malformedFurnaceProgressRejectsWithoutMutation() {
        var entity=new CompoundTag();var apex=new CompoundTag();apex.put("Inventory",new CompoundTag());apex.putInt("SmeltTime",40000);entity.put("ApexData",apex);
        var original=entity.copy();assertThrows(IllegalArgumentException.class,()->FantasyFurnitureInventoryMigration.convert(entity,"fantasyfurniture_nordic:furnace"));assertEquals(original,entity);
    }
}
