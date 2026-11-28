package com.ashley.blockmigrator.migration.compat;

import java.util.*;
import net.minecraft.nbt.*;

/** Unknown mod block entities are not covered by vanilla's named inventory DFU schemas. */
public final class InventoryItemStackMigration {
    private InventoryItemStackMigration() {}
    public static int migrate(Tag root){return visit(root,"",0);}
    private static int visit(Tag raw,String field,int depth) {
        if(depth>128)throw new IllegalArgumentException("Inventory nesting exceeds 128");
        int changed=0;
        if(raw instanceof CompoundTag c) {
            if(SavedPayloadClassification.isItem(c,field)&&c.contains("Count")&&!c.contains("count")) {
                CompoundTag converted=TradingPostMigration.item(c);
                if(c.contains("Slot")&&!converted.isEmpty())converted.put("Slot",c.get("Slot").copy());
                if(c.contains("realCount")&&!converted.isEmpty())converted.put("realCount",c.get("realCount").copy());
                if(!converted.equals(c)) {
                    for(String k:List.copyOf(c.getAllKeys()))c.remove(k);
                    for(String k:converted.getAllKeys())c.put(k,converted.get(k));changed++;
                }
            }
            for(String key:List.copyOf(c.getAllKeys()))if(!SavedPayloadClassification.archived(key)&&!Set.of("sections","camo_stack").contains(key))changed+=visit(c.get(key),key,depth+1);
        }else if(raw instanceof ListTag list)for(Tag child:list)changed+=visit(child,field,depth+1);
        return changed;
    }
}
