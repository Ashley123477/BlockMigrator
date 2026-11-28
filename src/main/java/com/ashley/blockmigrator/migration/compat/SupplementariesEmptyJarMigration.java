package com.ashley.blockmigrator.migration.compat;

import net.minecraft.nbt.*;

/** Only the observed, proven empty old SoftFluidTank is converted here. */
final class SupplementariesEmptyJarMigration {
    private SupplementariesEmptyJarMigration() {}
    static int convert(CompoundTag chunk) {
        int changed=0;
        for(Tag raw:chunk.getList("block_entities",Tag.TAG_COMPOUND)) {
            var entity=(CompoundTag)raw;
            if(!entity.getString("id").equals("supplementaries:jar"))continue;
            var old=entity.getCompound("FluidHolder");
            if(old.contains("id")||!old.getString("Fluid").equals("minecraft:empty")
                    ||!old.contains("Count",Tag.TAG_ANY_NUMERIC)||old.getInt("Count")!=0)continue;
            var modern=new CompoundTag();modern.putString("id","moonlight:empty");modern.putInt("count",0);
            entity.put("blockmigrator:legacyEmptyJarFluid",old.copy());entity.put("FluidHolder",modern);changed++;
        }
        return changed;
    }
}
