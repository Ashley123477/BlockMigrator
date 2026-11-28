package com.ashley.npcverification.mixin;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
/** Test-only provenance for unexpected shutdowns. Does not modify server behavior. */
@Mixin(MinecraftServer.class)
public abstract class ServerHaltTrace {
    @Inject(method="halt",at=@At("HEAD"))
    private void npcverification$trace(boolean wait,CallbackInfo ci) {
        new Exception("NPC_VERIFIER_HALT_TRACE").printStackTrace();
    }
}
