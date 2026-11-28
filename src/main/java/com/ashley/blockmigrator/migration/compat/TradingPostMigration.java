package com.ashley.blockmigrator.migration.compat;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.datafix.fixes.References;
import net.minecraft.nbt.NbtOps;
import com.mojang.serialization.Dynamic;
import net.minecraft.SharedConstants;

/** Old economy trading posts: modern inventories and preserved native price state. */
public final class TradingPostMigration {
    private TradingPostMigration() {}
    public static void convert(CompoundTag entity) {
        entity.putString("id", "ceconomy:trading_post");
        if (!entity.contains("TradeStack") && entity.contains("StackForSale", Tag.TAG_COMPOUND)) {
            entity.put("TradeStack", item(entity.getCompound("StackForSale")));
        }
        if (!entity.contains("Inventory")) {
            CompoundTag inventory = new CompoundTag();
            ListTag items = new ListTag();
            for (Tag raw : entity.getList("Items", Tag.TAG_COMPOUND)) {
                CompoundTag source = (CompoundTag) raw;
                CompoundTag converted = item(source);
                if (converted.isEmpty()) continue;
                converted.putInt("Slot", source.getInt("Slot"));
                items.add(converted);
            }
            inventory.putInt("Size", 27);
            inventory.put("Items", items);
            entity.put("Inventory", inventory);
        }
        if (!entity.contains("TradePrice")) {
            long price = entity.getBoolean("IsDynamic") ? Math.round(entity.getDouble("CurrentPrice"))
                    : Math.round(entity.getLong("StartingPrice") *
                            (entity.getBoolean("AdminMode") && entity.contains("Modifier", Tag.TAG_ANY_NUMERIC) ? entity.getDouble("Modifier") : 1.0));
            entity.putLong("TradePrice", Math.max(0, price));
        }
        CompoundTag security = entity.getCompound("Security");
        if (!entity.contains("OwnerName") && security.contains("OwnerName")) entity.put("OwnerName", security.get("OwnerName").copy());
        if (!entity.contains("OwnerID") && security.hasUUID("OwnerID")) entity.putUUID("OwnerID", security.getUUID("OwnerID"));
        EconomyOwnerMigration.convert(entity);
    }

    static CompoundTag item(CompoundTag old) {
        if (EmptyItemStackMigration.empty(old)) return new CompoundTag();
        if (old.contains("count") || old.getString("id").isEmpty()) {
            var copy = old.copy();
            CreateSchematicItemMigration.fix(copy);
            return EtchedItemMigration.item(copy);
        }
        var source = old.copy();
        // Count identifies the legacy stack schema. The framed_gate registry ID changed
        // meaning; modern count-based hinged-gate items must never be renamed.
        if (source.getString("id").equals("framedblocks:framed_gate"))
            source.putString("id", "framedblocks:framed_fence_gate");
        else if (source.getString("id").equals("framedblocks:framed_gate_door"))
            source.putString("id", "framedblocks:framed_gate");
        var converted = (CompoundTag) DataFixers.getDataFixer().update(References.ITEM_STACK,
                new Dynamic<>(NbtOps.INSTANCE, source), 2975,
                SharedConstants.getCurrentVersion().getDataVersion().getVersion()).getValue();
        CreateSchematicItemMigration.fix(converted);
        return EtchedItemMigration.item(converted);
    }
}
