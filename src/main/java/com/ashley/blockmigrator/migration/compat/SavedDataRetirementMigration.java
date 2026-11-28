package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.MigrationManager;
import net.minecraft.nbt.*;

/** Approved item conversion in custom saved data, with paired AE2 key/amount retirement. */
public final class SavedDataRetirementMigration {
    private SavedDataRetirementMigration() {}
    public static CompoundTag migrate(CompoundTag original) {
        if(!MigrationManager.INSTANCE.hasMigrationSet())return original;
        try {
            return convert(original,StandaloneMigration.retireCars());
        } catch(RuntimeException error) {
            com.ashley.blockmigrator.BlockMigrator.LOGGER.warn("[BlockMigrator] Custom saved data retirement skipped; original data retained: {}",error.toString());
            return original;
        }
    }
    static CompoundTag convert(CompoundTag original) {
        return convert(original,false);
    }
    static CompoundTag convert(CompoundTag original,boolean removeCars) {
        CompoundTag copy=original.copy();
        retireDisks(copy,removeCars);
        return StandaloneMigration.items(copy,removeCars);
    }
    private static void retireDisks(Tag raw,boolean removeCars) {
        if(raw instanceof ListTag list) {
            for(Tag child:list)retireDisks(child,removeCars);
        } else if(raw instanceof CompoundTag tag) {
            // AE2 Things stores all disk contents in this manager list, separately from disk items.
            if(tag.contains("disklist",Tag.TAG_LIST))tag.put("disklist",new ListTag());
            if(tag.contains("backpackContents",Tag.TAG_LIST)&&tag.contains("accessLogRecords",Tag.TAG_LIST)) {
                tag.put("backpackContents",new ListTag());tag.put("accessLogRecords",new ListTag());
            }
            if(tag.contains("keys",Tag.TAG_LIST) && tag.contains("amts",Tag.TAG_LONG_ARRAY)) {
                ListTag keys=tag.getList("keys",Tag.TAG_COMPOUND);
                long[] amounts=tag.getLongArray("amts");
                if(keys.size()!=amounts.length)throw new IllegalArgumentException("AE2 disk key/amount length mismatch; saved data left untouched");
                ListTag kept=new ListTag();java.util.List<Long> counts=new java.util.ArrayList<>();long total=0;boolean changed=false;
                for(int i=0;i<keys.size();i++) {
                    CompoundTag key=keys.getCompound(i);
                    String id=key.getString("id");
                    if("ae2:i".equals(key.getString("#c")) && (id.startsWith("simpleplanes:") || (removeCars && id.startsWith("car:")))) {changed=true;continue;}
                    kept.add(key.copy());counts.add(amounts[i]);total=Math.addExact(total,amounts[i]);
                }
                if(changed) {
                    tag.put("keys",kept);tag.putLongArray("amts",counts.stream().mapToLong(Long::longValue).toArray());tag.putLong("ic",total);
                }
            }
            for(String name:tag.getAllKeys()) {
                Tag child=tag.get(name);
                if(child instanceof CompoundTag || child instanceof ListTag)retireDisks(child,removeCars);
            }
        }
    }
}
