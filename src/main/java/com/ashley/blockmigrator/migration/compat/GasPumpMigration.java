package com.ashley.blockmigrator.migration.compat;

import net.minecraft.nbt.CompoundTag;

/** A native empty Nifty pump; retired Car inventory/fuel/trading data stays recoverable. */
final class GasPumpMigration {
    private GasPumpMigration() {}
    static CompoundTag convert(CompoundTag source,String targetEntity) {
        var result=new CompoundTag();result.putString("id",targetEntity);
        for(String coordinate:java.util.List.of("x","y","z"))result.putInt(coordinate,source.getInt(coordinate));
        var recovery=new CompoundTag();recovery.put("blockmigrator:legacy_gas_pump",source.copy());
        result.put("NeoForgeData",recovery);
        return result;
    }
}
