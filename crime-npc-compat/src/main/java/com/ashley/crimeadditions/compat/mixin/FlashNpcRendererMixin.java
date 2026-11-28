package com.ashley.crimeadditions.compat.mixin;

import com.ashley.crimeadditions.compat.FlashNpcClient;
import net.minecraft.resources.ResourceLocation;
import noppes.npcs.entity.EntityNPCInterface;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Archived source skins apply only to migrated NPCs; shared native caches stay untouched. */
@Pseudo
@Mixin(targets="noppes.npcs.client.renderer.RenderNPCInterface",remap=false)
public abstract class FlashNpcRendererMixin {
    @Inject(method="getTextureLocation(Lnoppes/npcs/entity/EntityNPCInterface;)Lnet/minecraft/resources/ResourceLocation;",at=@At("HEAD"),cancellable=true)
    private void archivedSkin(EntityNPCInterface npc,CallbackInfoReturnable<ResourceLocation> result) {
        var texture=FlashNpcClient.archivedTexture(npc);
        if(texture!=null)result.setReturnValue(texture);
    }
}
