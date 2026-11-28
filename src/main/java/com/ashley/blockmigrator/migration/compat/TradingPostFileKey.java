package com.ashley.blockmigrator.migration.compat;

import net.minecraft.nbt.CompoundTag;

/** Retains the external spreadsheet row identity independently of native trade data. */
public final class TradingPostFileKey {
    private TradingPostFileKey() {}
    public static String read(CompoundTag tag) {return tag.getString("FileKey");}
    public static void write(CompoundTag tag,String key) {if(!key.isEmpty())tag.putString("FileKey",key);}
}
