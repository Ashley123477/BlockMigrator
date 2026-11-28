package com.ashley.blockmigrator.mixin;

import com.ashley.blockmigrator.migration.compat.StandaloneMigration;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import java.util.List;
import net.minecraft.world.level.chunk.storage.EntityStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(EntityStorage.class)
public class EntityStorageMixin {
    @ModifyArg(method="*",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/EntityType;loadEntitiesRecursive(Ljava/util/List;Lnet/minecraft/world/level/Level;)Ljava/util/stream/Stream;"),index=0)
    private List<? extends Tag> blockmigrator$beforeEntityDecode(List<? extends Tag> entities) {
        return entities instanceof ListTag list ? StandaloneMigration.entities(list) : entities;
    }
}
