package com.ashley.blockmigrator.migration.compat;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Verified 1.18.2 RegionProfile + AABB contract: sorted endpoints, [min,max).
 * Zero axes remain zero; globals retain their original geometry and global flag.
 */
final class ProtectorLegacyGeometryMigration {
    private ProtectorLegacyGeometryMigration() {}
    static void convert(CompoundTag entity) {
        CompoundTag offset=entity.getCompound("RegionOffset").copy(),size=entity.getCompound("RegionEdge").copy();
        if(!entity.contains("RegionOffset",Tag.TAG_COMPOUND)||!entity.contains("RegionEdge",Tag.TAG_COMPOUND))
            throw new IllegalArgumentException("Protector geometry must contain offset and edge compounds");
        boolean changed=false;
        boolean representable=true;
        for(String axis:new String[]{"X","Y","Z"}) {
            String key="loc"+axis;
            if(!offset.contains(key,Tag.TAG_INT)||!size.contains(key,Tag.TAG_INT)||!entity.contains(axis.toLowerCase(),Tag.TAG_INT))
                throw new IllegalArgumentException("Protector geometry must contain integer axis "+axis);
            int o=offset.getInt(key),s=size.getInt(key),p=entity.getInt(axis.toLowerCase());
            long start=(long)p+o,end=start+s;
            if(start<Integer.MIN_VALUE||start>Integer.MAX_VALUE||end<Integer.MIN_VALUE||end>Integer.MAX_VALUE)
                throw new IllegalArgumentException("Legacy protector endpoint overflow on "+axis);
            if(s<0) {
                long canonicalOffset=(long)o+s,canonicalSize=-(long)s;
                if(canonicalOffset<Integer.MIN_VALUE||canonicalOffset>Integer.MAX_VALUE||canonicalSize>Integer.MAX_VALUE)representable=false;
                else {offset.putInt(key,(int)canonicalOffset);size.putInt(key,(int)canonicalSize);changed=true;}
            }
        }
        // A valid legacy AABB can need a size/offset wider than signed int when
        // canonicalized. Permanent CPlots compatibility reads signed endpoints;
        // retain that exact representation instead of rejecting valid protection.
        if(!representable)return;
        if(changed) {
            if(!entity.contains("CPlotsOriginalGeometry")) {
                CompoundTag original=new CompoundTag();original.put("RegionOffset",entity.getCompound("RegionOffset").copy());original.put("RegionEdge",entity.getCompound("RegionEdge").copy());
                entity.put("CPlotsOriginalGeometry",original);
            }
            entity.put("RegionOffset",offset);entity.put("RegionEdge",size);
        }
    }
}
