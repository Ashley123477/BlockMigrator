package com.ashley.blockmigrator.migration.compat;

import net.minecraft.nbt.CompoundTag;

/** Reuse vanilla potion DFU to convert legacy effects/colors into potion_contents. */
final class PotionCakeMigration {
    private PotionCakeMigration() {}
    static CompoundTag contents(CompoundTag legacy) {
        CompoundTag potion = new CompoundTag();
        potion.putString("id", "minecraft:potion"); potion.putByte("Count", (byte)1);
        potion.put("tag", legacy.copy());
        return TradingPostMigration.item(potion).getCompound("components").getCompound("minecraft:potion_contents").copy();
    }
}
