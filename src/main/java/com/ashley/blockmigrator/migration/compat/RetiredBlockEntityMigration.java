package com.ashley.blockmigrator.migration.compat;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/** Removes retired data only after the accepted palette pass has made its position air. */
final class RetiredBlockEntityMigration {
    private RetiredBlockEntityMigration() {}
    static int migrate(CompoundTag chunk) {
        ListTag old = chunk.getList("block_entities", Tag.TAG_COMPOUND);
        ListTag kept = new ListTag();
        int removed = 0;
        for (int i = 0; i < old.size(); i++) {
            CompoundTag entity = old.getCompound(i);
            String id = entity.getString("id");
            // The approved Nifty replacement archives this complete legacy record
            // in the subsequent auxiliary pass, including now-unavailable Car items.
            if(id.equals("car:gas_station") && FramedBlocksMigration.blockAt(chunk,entity).equals("nifty:gas_pump")) {
                kept.add(entity.copy());continue;
            }
            // Seared cobble's old smeltery membership has no meaning on the
            // approved plain cobbled-deepslate replacement (which has no BE).
            if(id.equals("tconstruct:smeltery_component")
                    && FramedBlocksMigration.blockAt(chunk,entity).equals("minecraft:cobbled_deepslate")) {removed++;continue;}
            boolean retired = id.equals("ashleyscrimeadditions:reaction_block")
                    || id.startsWith("waterframes:") || id.startsWith("buddycards:")
                    || id.startsWith("biggerreactors:reactor_") || id.startsWith("car:") || id.startsWith("simpleplanes:")||id.startsWith("sophisticatedbackpacks:");
            retired |= java.util.Set.of("thermal:machine_pulverizer", "thermal:machine_pyrolyzer", "thermal:machine_press",
                    "thermal:dynamo_magmatic", "thermal:dynamo_stirling", "tconstruct:smeltery", "tconstruct:scorched_tank",
                    "tconstruct:tank", "tconstruct:scorched_fuel_tank", "tconstruct:scorched_fuel_gauge",
                    "thermal:device_water_gen", "tconstruct:smeltery_controller", "tconstruct:tinkers_anvil", "tconstruct:scorched_anvil", "tconstruct:tinker_station", "tconstruct:part_builder", "cgm:workbench").contains(id);
            if (retired && FramedBlocksMigration.blockAt(chunk, entity).equals("minecraft:air")) removed++;
            else {
                CompoundTag cleaned=entity.copy();
                removed+=removeCarItems(cleaned,0);
                kept.add(cleaned);
            }
        }
        if (removed > 0) chunk.put("block_entities", kept);
        return removed;
    }
    private static boolean carItem(Tag tag) {
        return tag instanceof CompoundTag c && c.getString("id").startsWith("car:")
                && (c.contains("Count",Tag.TAG_ANY_NUMERIC)||c.contains("count",Tag.TAG_ANY_NUMERIC));
    }
    static int removeCarItems(Tag tag,int depth) {
        if(depth>64)return 0;
        int removed=0;
        if(tag instanceof ListTag list) {
            for(int i=list.size()-1;i>=0;i--) {
                if(carItem(list.get(i))) {list.remove(i);removed++;}
                else removed+=removeCarItems(list.get(i),depth+1);
            }
        } else if(tag instanceof CompoundTag c) {
            if(c.getString("id").equals("calemieconomy:trading_post")||c.getString("id").equals("ceconomy:trading_post"))return 0;
            for(String key:new java.util.ArrayList<>(c.getAllKeys())) {
                if(SavedPayloadClassification.archived(key))continue;
                if(carItem(c.get(key))) {
                    CompoundTag empty=new CompoundTag();
                    c.put(key,empty);removed++;
                } else removed+=removeCarItems(c.get(key),depth+1);
            }
        }
        return removed;
    }
}
