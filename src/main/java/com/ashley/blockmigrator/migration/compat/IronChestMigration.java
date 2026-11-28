package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.migration.compile.CompiledMigrationSet;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

/** Verified against IronChests 13.2.11 and Sophisticated Storage 1.6.1.2147 save/load code. */
final class IronChestMigration {
    private IronChestMigration() {}
    private static final Map<String,Integer> CAPACITIES=Map.of(
            "iron",54,"gold",81,"diamond",108,"copper",45,"crystal",108,"obsidian",108,"dirt",1);
    record Plan(Map<Integer,CompoundTag> replacements,List<String> errors,List<String> warnings) {
        void commit(CompoundTag chunk) {
            if(replacements.isEmpty())return;
            ListTag entities=chunk.getList("block_entities",Tag.TAG_COMPOUND).copy();
            replacements.forEach(entities::set);
            chunk.put("block_entities",entities);
        }
    }
    static Plan prepare(CompoundTag chunk,CompiledMigrationSet set,CompatibilitySnapshot snapshot) {
        var replacements=new java.util.HashMap<Integer,CompoundTag>();
        var errors=new ArrayList<String>();var warnings=new ArrayList<String>();
        ListTag entities=chunk.getList("block_entities",Tag.TAG_COMPOUND);
        for(int i=0;i<entities.size();i++) {
            CompoundTag source=entities.getCompound(i);String id=source.getString("id");
            if(!id.startsWith("ironchest:"))continue;
            String block=FramedBlocksMigration.blockAt(chunk,source);
            var rule=set.match(block,BlockStateTag.ofId(block));
            if(rule==null || rule.isConditional() || rule.targetId()==null
                    || !rule.targetId().startsWith("sophisticatedstorage:"))continue;
            try {
                if(!id.equals(block))throw new IllegalArgumentException("Chest entity does not match its block");
                String targetEntity=snapshot.entityByBlock().get(rule.targetId());
                if(targetEntity==null)throw new IllegalArgumentException("Target chest entity type unavailable");
                CompoundTag converted=convert(source,targetEntity);
                for(Tag raw:source.getList("Items",Tag.TAG_COMPOUND)) {
                    String item=((CompoundTag)raw).getString("id");
                    if(!ApprovedItemMigration.handles(item) && !BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(item)))
                        warnings.add("Iron Chest contains an unregistered item requiring separate recovery: "+item);
                }
                if(id.contains(":trapped_"))warnings.add("Trapped Iron Chest converted to ordinary storage; redstone trap behavior is not retained");
                replacements.put(i,converted);
            } catch(RuntimeException e) {
                errors.add(id+" at "+source.getInt("x")+","+source.getInt("y")+","+source.getInt("z")+": "+e.getMessage());
            }
        }
        return new Plan(Map.copyOf(replacements),List.copyOf(errors),List.copyOf(warnings));
    }
    static CompoundTag convert(CompoundTag source,String targetEntity) {
        String tier=source.getString("id").substring("ironchest:".length()).replace("trapped_","").replace("_chest","");
        Integer capacity=CAPACITIES.get(tier);
        if(capacity==null)throw new IllegalArgumentException("Unknown Iron Chest tier");
        if(source.contains("LootTable") || !source.getString("Lock").isEmpty())
            throw new IllegalArgumentException("Unresolved loot or locked chest requires manual recovery");
        if(source.contains("Items") && (!source.contains("Items",Tag.TAG_LIST)
                || (!source.getList("Items",Tag.TAG_COMPOUND).isEmpty() && source.getList("Items",Tag.TAG_COMPOUND).getElementType()!=Tag.TAG_COMPOUND)
                || ((ListTag)source.get("Items")).size()!=source.getList("Items",Tag.TAG_COMPOUND).size()))
            throw new IllegalArgumentException("Malformed chest inventory");
        ListTag items=new ListTag();var used=new HashSet<Integer>();
        for(Tag raw:source.getList("Items",Tag.TAG_COMPOUND)) {
            CompoundTag old=(CompoundTag)raw;
            if(!old.contains("Slot",Tag.TAG_ANY_NUMERIC))throw new IllegalArgumentException("Missing item slot");
            int slot=old.getInt("Slot");
            if(slot<0 || slot>=capacity || !used.add(slot))throw new IllegalArgumentException("Invalid or duplicate item slot "+slot);
            if(old.getString("id").isEmpty())throw new IllegalArgumentException("Missing item id");
            CompoundTag item=TradingPostMigration.item(old);
            item.putInt("Slot",slot);items.add(item);
        }
        // Wrapper honors saved sizes and only promotes them upwards to configured defaults.
        // Omit optional Size: InventoryHandler then uses the wrapper's promoted capacity.
        // A smaller explicit Size would shrink it again when configured defaults are larger.
        CompoundTag inventory=new CompoundTag();inventory.put("Items",items);
        CompoundTag contents=new CompoundTag();contents.put("inventory",inventory);
        CompoundTag wrapper=new CompoundTag();wrapper.put("contents",contents);
        wrapper.putInt("numberOfInventorySlots",capacity);
        CompoundTag result=source.copy();result.putString("id",targetEntity);result.put("storageWrapper",wrapper);
        if(source.contains("CustomName",Tag.TAG_STRING))result.put("displayName",source.get("CustomName").copy());
        result.remove("Items");return result;
    }
}
