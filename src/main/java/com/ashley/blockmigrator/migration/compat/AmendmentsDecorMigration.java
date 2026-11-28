package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.migration.compile.CompiledMigrationSet;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import net.minecraft.nbt.*;

final class AmendmentsDecorMigration {
    private AmendmentsDecorMigration() {}
    static CompoundTag convert(CompoundTag source, CompiledMigrationSet set) {
        CompoundTag result = source.copy();
        if (source.getString("id").equals("supplementaries:ceiling_banner") && !source.contains("patterns")) {
            result.putString("id", "minecraft:banner");
            result = (CompoundTag)net.minecraft.util.datafix.DataFixers.getDataFixer().update(
                    net.minecraft.util.datafix.fixes.References.BLOCK_ENTITY,
                    new com.mojang.serialization.Dynamic<>(NbtOps.INSTANCE, result), 2975,
                    net.minecraft.SharedConstants.getCurrentVersion().getDataVersion().getVersion()).getValue();
        } else if (source.getString("id").equals("supplementaries:hanging_flower_pot") && !source.contains("Mimic")) {
            if (!source.contains("Pot",Tag.TAG_COMPOUND) || !source.getCompound("Pot").contains("Name",Tag.TAG_STRING))
                throw new IllegalArgumentException("Missing saved hanging pot state");
            BlockStateTag held = BlockStateTag.fromNbt(source.getCompound("Pot"));
            var rule = set == null ? null : set.match(held.id(), held);
            if (rule != null && rule.targetId() != null) held = rule.transform().apply(held,rule.target(),null);
            result.put("Mimic",held.toNbt());
        }
        return result;
    }
}
