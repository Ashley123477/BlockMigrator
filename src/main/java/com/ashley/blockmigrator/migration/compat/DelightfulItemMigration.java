package com.ashley.blockmigrator.migration.compat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

/** Same-ID Delightful items and the three verified jelly-to-jam successor names. */
final class DelightfulItemMigration {
    private DelightfulItemMigration() {}
    private static final Map<String,String> RENAMES=Map.of(
            "delightful:jelly_bottle","delightful:jam_jar",
            "delightful:glow_jelly_bottle","delightful:glow_jam_jar",
            "delightful:nut_butter_and_jelly_sandwich","delightful:nut_butter_and_jam_sandwich");
    record Outcome(int items,List<String> warnings) {}
    static Outcome migrate(CompoundTag chunk) {
        return migrate(chunk,id->BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(id)));
    }
    static Outcome migrate(CompoundTag chunk,Predicate<String> registered) {
        var warnings=new ArrayList<String>();int[] count={0};
        ListTag entities=chunk.getList("block_entities",Tag.TAG_COMPOUND);
        ListTag updated=null;
        for(int i=0;i<entities.size();i++) {
            CompoundTag original=entities.getCompound(i);
            if(!contains(original,0))continue;
            int before=count[0];
            CompoundTag converted=(CompoundTag)visit(original,0,registered,count,warnings);
            if(count[0]>before) {
                if(updated==null)updated=entities.copy();
                updated.set(i,converted);
            }
        }
        if(updated!=null)chunk.put("block_entities",updated);
        return new Outcome(count[0],List.copyOf(warnings));
    }
    private static boolean item(CompoundTag tag) {
        return tag.getString("id").startsWith("delightful:")
                && (tag.contains("Count",Tag.TAG_ANY_NUMERIC)||tag.contains("count",Tag.TAG_ANY_NUMERIC));
    }
    private static boolean contains(Tag tag,int depth) {
        if(depth>64)return false;
        if(tag instanceof CompoundTag c) {
            if(item(c))return true;
            for(String key:c.getAllKeys())if(!SavedPayloadClassification.archived(key)&&contains(c.get(key),depth+1))return true;
        } else if(tag instanceof ListTag list)for(Tag child:list)if(contains(child,depth+1))return true;
        return false;
    }
    private static Tag visit(Tag tag,int depth,Predicate<String> registered,int[] count,List<String> warnings) {
        if(depth>64)return tag.copy();
        if(tag instanceof ListTag list) {
            ListTag result=new ListTag();
            for(Tag child:list)result.add(visit(child,depth+1,registered,count,warnings));
            return result;
        }
        if(!(tag instanceof CompoundTag original))return tag.copy();
        CompoundTag result=original.copy();
        for(String key:original.getAllKeys())if(!SavedPayloadClassification.archived(key))result.put(key,visit(original.get(key),depth+1,registered,count,warnings));
        if(!item(result))return result;
        String id=result.getString("id"),target=RENAMES.getOrDefault(id,id);
        if(!registered.test(target)) {
            warnings.add("Delightful item has no registered successor; retained unchanged: "+id);
            return result;
        }
        boolean legacy=result.contains("Count",Tag.TAG_ANY_NUMERIC);
        if(!legacy&&target.equals(id))return result;
        result.putString("id",target);
        CompoundTag converted=TradingPostMigration.item(result);
        if(result.contains("Slot"))converted.put("Slot",result.get("Slot").copy());
        count[0]++;
        return converted;
    }
}
