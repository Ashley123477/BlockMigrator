package com.ashley.blockmigrator.mixin;

import com.ashley.blockmigrator.migration.compat.StandaloneMigration;
import java.util.Optional;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.storage.PlayerDataStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlayerDataStorage.class)
public class PlayerDataStorageMixin {
    @Inject(method="load(Lnet/minecraft/world/entity/player/Player;Ljava/lang/String;)Ljava/util/Optional;",
            at=@At("RETURN"),cancellable=true)
    private void blockmigrator$beforePlayerDecode(Player player,String suffix,CallbackInfoReturnable<Optional<CompoundTag>> cir) {
        cir.setReturnValue(cir.getReturnValue().map(StandaloneMigration::player));
    }
}
