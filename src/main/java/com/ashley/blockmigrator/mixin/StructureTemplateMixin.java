package com.ashley.blockmigrator.mixin;

import com.ashley.blockmigrator.migration.compat.StructureTemplateMigration;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(StructureTemplate.class)
public class StructureTemplateMixin {
    @ModifyVariable(method="load",at=@At("HEAD"),argsOnly=true,ordinal=0)
    private CompoundTag blockmigrator$beforeStructureDecode(CompoundTag tag) {
        return StructureTemplateMigration.migrate(tag);
    }
}
