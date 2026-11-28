package com.ashley.blockmigrator.migration.compat;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;

public final class WaySignMigration {
    private WaySignMigration() {}
    public static void convert(CompoundTag entity) {
        entity.putString("id", "supplementaries:way_sign");
        CompoundTag old = entity.getCompound("TextHolder");
        for (int index = 1; index <= 2; index++) {
            String side = index == 1 ? "Up" : "Down";
            if (entity.contains("Sign" + side)) continue;
            CompoundTag sign = new CompoundTag();
            sign.putBoolean("Active", entity.getBoolean(side));
            sign.putBoolean("Left", entity.getBoolean("Left" + side));
            sign.putFloat("Yaw", entity.getFloat("Yaw" + side));
            String wood = entity.getString("Type" + side);
            if (wood.isEmpty()) wood = "minecraft:oak";
            if (!wood.contains(":")) wood = "minecraft:" + wood;
            sign.putString("WoodType", wood);
            CompoundTag holder = new CompoundTag();
            holder.putString("color", old.contains("Color") ? old.getString("Color") : "black");
            holder.putBoolean("has_glowing_text", old.getBoolean("GlowingText"));
            holder.putBoolean("has_antique_ink", old.getBoolean("AntiqueInk"));
            holder.put("message", message(old.getString("Text" + index)));
            if (old.contains("FilteredText" + index)) holder.put("filtered_message", message(old.getString("FilteredText" + index)));
            sign.put("TextHolder", holder);
            entity.put("Sign" + side, sign);
        }
    }

    private static ListTag message(String json) {
        if (json.isBlank()) json = "{\"text\":\"\"}";
        ListTag list = new ListTag();
        list.add(JsonOps.INSTANCE.convertTo(NbtOps.INSTANCE, JsonParser.parseString(json)));
        return list;
    }
}
