package com.ashley.blockmigrator.migration.compat;

import net.minecraft.nbt.*;

/** The 10.2 component container schema supersedes 1.18 ApexData/Inventory. */
final class FantasyFurnitureInventoryMigration {
    private FantasyFurnitureInventoryMigration() {}
    static void convert(CompoundTag entity,String target) {
        if(!entity.contains("ApexData",Tag.TAG_COMPOUND))return;
        CompoundTag apex=entity.getCompound("ApexData");
        if(!apex.contains("Inventory"))return;
        if(!apex.contains("Inventory",Tag.TAG_COMPOUND))throw new IllegalArgumentException("Fantasy Inventory must be a compound");
        CompoundTag inventory=apex.getCompound("Inventory");
        if(inventory.contains("Items")&&!(inventory.get("Items") instanceof ListTag))throw new IllegalArgumentException("Fantasy Items must be a list");
        CompoundTag converted=inventory.copy();ListTag items=new ListTag();
        ListTag original=inventory.contains("Items")?(ListTag)inventory.get("Items"):new ListTag();
        for(Tag raw:original) {
            if(!(raw instanceof CompoundTag source))throw new IllegalArgumentException("Fantasy inventory member must be a compound");
            CompoundTag item=TradingPostMigration.item(source);
            if(!item.isEmpty()){if(source.contains("Slot"))item.put("Slot",source.get("Slot").copy());items.add(item);}
        }
        converted.put("Items",items);
        CompoundTag components=entity.getCompound("Components").copy();
        boolean furnace=target.endsWith(":furnace")||target.endsWith(":oven")||target.endsWith(":cooking_spit");
        String key=furnace?"fantasyfurniture:furnace/smelting":target.contains("bookshelf")?"fantasyfurniture:inventory/bookshelf":"fantasyfurniture:inventory";
        if(furnace) {
            if(inventory.contains("Size")&&inventory.getInt("Size")!=3)throw new IllegalArgumentException("Fantasy furnace inventory size must be three");
            for(Tag raw:items) {
                var item=(CompoundTag)raw;int slot=item.getInt("Slot");
                if(!item.contains("Slot")||slot<0||slot>=3)throw new IllegalArgumentException("Fantasy furnace item slot outside capacity");
            }
            for(String[] field:new String[][]{{"BurnTime","BurnTime"},{"SmeltTime","CookTime"},{"TotalSmeltTime","CookTimeTotal"}}) {
                if(apex.contains(field[0])&&!apex.contains(field[0],Tag.TAG_ANY_NUMERIC))throw new IllegalArgumentException("Fantasy furnace timer must be numeric: "+field[0]);
                int value=apex.getInt(field[0]);
                if(value<0||value>Short.MAX_VALUE)throw new IllegalArgumentException("Fantasy furnace timer outside native range: "+field[0]);
                converted.putShort(field[1],(short)value);
            }
            if(apex.contains("RecipesUsed")&&!apex.contains("RecipesUsed",Tag.TAG_COMPOUND))throw new IllegalArgumentException("Fantasy furnace recipes must be a compound");
            var recipes=apex.getCompound("RecipesUsed").copy();
            for(String recipe:recipes.getAllKeys()) {
                if(net.minecraft.resources.ResourceLocation.tryParse(recipe)==null||!recipes.contains(recipe,Tag.TAG_ANY_NUMERIC)||recipes.getInt(recipe)<0)
                    throw new IllegalArgumentException("Invalid Fantasy furnace recipe usage");
            }
            converted.put("RecipesUsed",recipes);
        }
        if(components.contains(key)&&!components.get(key).equals(converted))throw new IllegalArgumentException("Conflicting Fantasy inventory components; preserve both for review");
        components.put(key,converted);entity.put("Components",components);
        // Archive the exact input, and remove its inactive duplicate after successful conversion.
        if(!entity.contains("blockmigrator:legacyFantasyInventory"))entity.put("blockmigrator:legacyFantasyInventory",inventory.copy());
        if(furnace) {
            entity.put("blockmigrator:legacyFantasyFurnace",apex.copy());
            for(String field:java.util.List.of("BurnTime","SmeltTime","TotalSmeltTime","RecipesUsed"))apex.remove(field);
        }
        apex.remove("Inventory");if(apex.isEmpty())entity.remove("ApexData");
    }
}
