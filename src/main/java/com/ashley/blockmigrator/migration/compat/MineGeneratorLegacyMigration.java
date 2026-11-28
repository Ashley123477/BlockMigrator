package com.ashley.blockmigrator.migration.compat;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Translate the verified CalemiCrime 1.18 mine geometry into CPlots' saved layout. */
final class MineGeneratorLegacyMigration {
    private MineGeneratorLegacyMigration() {}

    static void convert(CompoundTag entity) {
        CompoundTag additions = new CompoundTag();
        vector(entity, additions, "RegionOffset", "RegionOffset", false);
        vector(entity, additions, "RegionEdge", "RegionSize", true);
        if(entity.contains("OuterLayer")) {
            if(!entity.contains("OuterLayer",Tag.TAG_BYTE)||entity.getByte("OuterLayer")<0||entity.getByte("OuterLayer")>1)
                throw new IllegalArgumentException("Mine OuterLayer must be a boolean byte");
        }else if (entity.contains("HasOuterLayer")) {
            if (!entity.contains("HasOuterLayer", Tag.TAG_BYTE)
                    || entity.getByte("HasOuterLayer") < 0 || entity.getByte("HasOuterLayer") > 1) {
                throw new IllegalArgumentException("Mine HasOuterLayer must be a boolean byte");
            }
            additions.putBoolean("OuterLayer", entity.getBoolean("HasOuterLayer"));
        }
        // Commit only after validating all recognized legacy fields. Keep the original
        // tags as evidence; CPlots reads the modern fields and subsequent runs are no-ops.
        for (String key : additions.getAllKeys()) entity.put(key, additions.get(key).copy());
    }

    private static void vector(CompoundTag entity, CompoundTag additions, String legacy, String modern, boolean size) {
        for (String axis : new String[]{"X", "Y", "Z"}) {
            String key=modern+axis;
            // Presence is authoritative per axis, even for a deliberately stored zero.
            if(entity.contains(key)) { integer(entity,key,size);continue; }
            if(!entity.contains(legacy))continue;
            if(!entity.contains(legacy,Tag.TAG_COMPOUND))throw new IllegalArgumentException("Mine "+legacy+" must be a compound");
            additions.putInt(key,integer(entity.getCompound(legacy),"loc"+axis,size));
        }
    }

    private static int integer(CompoundTag tag, String key, boolean size) {
        if (!tag.contains(key, Tag.TAG_INT)) throw new IllegalArgumentException("Mine geometry " + key + " must be an integer");
        int value = tag.getInt(key);
        if (size && value < 0) throw new IllegalArgumentException("Mine size " + key + " must be nonnegative");
        return value;
    }
}
