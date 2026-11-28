package com.ashley.crimeadditions.compat.mixin;

import net.minecraft.core.HolderLookup;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** This port's GUI item decoder assumes an integrated server on multiplayer clients. */
@Pseudo
@Mixin(targets={"noppes.npcs.api.wrapper.gui.CustomGuiItemRendererWrapper","noppes.npcs.api.wrapper.gui.CustomGuiButtonWrapper"},remap=false)
public abstract class FlashNpcGuiItemMixin {
    @Redirect(method="fromNBT",at=@At(value="INVOKE",target="Lnoppes/npcs/NBTTags;getProvider()Lnet/minecraft/core/HolderLookup$Provider;"))
    private HolderLookup.Provider clientRegistry() {
        var level=net.minecraft.client.Minecraft.getInstance().level;
        if(level==null)throw new IllegalStateException("CustomNPCs GUI item received without a client level");
        return level.registryAccess();
    }
}
