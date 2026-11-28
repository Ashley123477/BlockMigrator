package com.ashley.blockmigrator.migration.compat;

import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.entity.SignText;

/** FramedBlocks 5.x used lowercase, zero-based text fields, unlike vanilla signs. */
final class FramedSignTextMigration {
    private FramedSignTextMigration() {}
    static boolean hasLegacyText(CompoundTag entity) {
        for(int i=0;i<4;i++)if(entity.contains("text"+i,Tag.TAG_STRING))return true;
        return false;
    }
    static void convert(CompoundTag entity) {
        if (!entity.contains("front_text")) {
            Component[] lines=new Component[4];
            for(int i=0;i<4;i++) {
                String json=entity.getString("text"+i);
                Component line=json.isBlank()||json.trim().equals("null")?Component.empty():Component.Serializer.fromJson(json,RegistryAccess.EMPTY);
                lines[i]=line==null?Component.empty():line;
            }
            var text=new SignText(lines,lines.clone(),DyeColor.byName(entity.getString("color"),DyeColor.BLACK),entity.getBoolean("glowingText"));
            entity.put("front_text",SignText.DIRECT_CODEC.encodeStart(NbtOps.INSTANCE,text).getOrThrow());
        }
        // Old signs rendered one face. A modern side already present is authoritative.
        if (!entity.contains("back_text"))entity.put("back_text",SignText.DIRECT_CODEC.encodeStart(NbtOps.INSTANCE,new SignText()).getOrThrow());
        // Retain source fields for recovery; modern fields prevent repeated conversion.
    }
}
