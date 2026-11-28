package com.ashley.blockmigrator.mixin;

import com.ashley.blockmigrator.migration.compat.CreateContraptionMigration;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Optional hook also covers carriage entities reconstructed from Create's train saved data. */
@Pseudo
@Mixin(targets="com.simibubi.create.content.contraptions.Contraption",remap=false)
public class CreateContraptionMixin {
    @ModifyVariable(method="fromNBT",at=@At("HEAD"),argsOnly=true,ordinal=0,remap=false)
    private static CompoundTag blockmigrator$beforeContraptionDecode(CompoundTag tag) {
        return CreateContraptionMigration.migrate(tag);
    }
}
