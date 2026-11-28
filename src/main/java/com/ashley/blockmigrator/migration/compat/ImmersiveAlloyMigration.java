package com.ashley.blockmigrator.migration.compat;

import net.minecraft.nbt.*;
import java.util.Set;

/** Convert the observed 2x2x2 alloy smelter's slots, furnace state and helper positions. */
final class ImmersiveAlloyMigration {
    private ImmersiveAlloyMigration() {}
    static void convert(CompoundTag entity, String block, CompatibilitySnapshot snapshot) {
        convert(entity,block,snapshot,id->net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(net.minecraft.resources.ResourceLocation.parse(id)));
    }
    static void convert(CompoundTag entity, String block, CompatibilitySnapshot snapshot,java.util.function.Predicate<String> registered) {
        String old=entity.getString("id");boolean master=old.equals("immersiveengineering:alloysmelter_master");
        String target="immersiveengineering:alloy_smelter_"+(master?"master":"dummy");
        if(!block.equals("immersiveengineering:alloy_smelter")||!snapshot.entityIds().contains(target))
            throw new IllegalArgumentException("IE alloy smelter target unavailable");
        var allowed=Set.of("id","x","y","z","keepPacked","formed","Items","ForgeCaps","offset","posInMultiblock","process","processMax","burnTime","lastBurnTime","redstoneControlInverted");
        if(!allowed.containsAll(entity.getAllKeys())||!entity.getCompound("ForgeCaps").isEmpty()
                ||!entity.contains("Items",Tag.TAG_LIST)
                ||entity.getBoolean("redstoneControlInverted")||!entity.getBoolean("formed"))
            throw new IllegalArgumentException("IE alloy smelter requires additional inventory/control conversion");
        for(String key:java.util.List.of("process","processMax","burnTime","lastBurnTime"))
            if(!entity.contains(key,Tag.TAG_INT)||entity.getInt(key)<0)throw new IllegalArgumentException("Invalid IE furnace field "+key);
        var items=(ListTag)entity.get("Items");var inventoryItems=new ListTag();var slots=new java.util.HashSet<Integer>();
        for(Tag raw:items) {
            if(!(raw instanceof CompoundTag stack)||!stack.contains("Slot",Tag.TAG_ANY_NUMERIC))throw new IllegalArgumentException("Invalid IE inventory record");
            int slot=stack.getInt("Slot");if(!master||slot<0||slot>=4||!slots.add(slot))throw new IllegalArgumentException("Invalid IE inventory slot "+slot);
            if(ApprovedItemMigration.removed(stack.getString("id")))throw new IllegalArgumentException("IE stock requires a successor: "+stack.getString("id"));
            var item=TradingPostMigration.item(stack);
            if(item.isEmpty()||!registered.test(item.getString("id")))throw new IllegalArgumentException("Unsupported IE stock "+stack.getString("id"));
            item.putInt("Slot",slot);inventoryItems.add(item);
        }
        var position=entity.getCompound("posInMultiblock");
        for(String key:java.util.List.of("X","Y","Z"))if(!position.contains(key,Tag.TAG_INT)||position.getInt(key)<0||position.getInt(key)>1)
            throw new IllegalArgumentException("Invalid alloy smelter relative position");
        var original=entity.copy();
        for(String key:java.util.List.copyOf(entity.getAllKeys()))if(!Set.of("x","y","z","keepPacked").contains(key))entity.remove(key);
        entity.putString("id",target);entity.put("blockmigrator:legacy_ie_alloy",original);
        if(master) {
            var inventory=new CompoundTag();inventory.putInt("Size",4);inventory.put("Items",inventoryItems);entity.put("inventory",inventory);
            var furnace=new CompoundTag();for(String key:java.util.List.of("process","processMax","burnTime","lastBurnTime"))furnace.putInt(key,original.getInt(key));entity.put("furnace",furnace);
            // IE registers this state as an extra component as well. Its second
            // load would clear the slots if componentNBT were missing/empty.
            var component=new CompoundTag();component.put("inventory",inventory.copy());component.put("furnace",furnace.copy());
            var components=new ListTag();components.add(component);entity.put("componentNBT",components);
        } else entity.putIntArray("posInMB",new int[]{position.getInt("X"),position.getInt("Y"),position.getInt("Z")});
    }
}
