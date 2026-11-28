package com.ashley.crimeadditions.compat.mixin;
import com.ashley.crimeadditions.compat.FlashNpcCompatibility;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
/** This port closes the GUI after a canceled option event; dispatch owned options before that path. */
@Pseudo
@Mixin(targets="noppes.npcs.packets.server.SPacketDialogSelected",remap=false)
public abstract class FlashNpcOptionMixin extends noppes.npcs.packets.PacketServerBasic {
    @Shadow @Final private int dialogId;
    @Shadow @Final private int optionId;
    @Inject(method="handle",at=@At("HEAD"),cancellable=true)
    private void sourceOption(CallbackInfo callback) {
        if(npc==null||!npc.getPersistentData().contains(FlashNpcCompatibility.MARKER)||!com.ashley.crimeadditions.compat.FlashNpcEditorData.mode(npc.getPersistentData().getCompound(FlashNpcCompatibility.MARKER)).equals("migrated"))return;
        // Escape uses a negative option. The native path validates the dialogue ID,
        // fires its close event and clears PlayerData; this is not a graph choice.
        if(optionId<0)return;
        FlashNpcCompatibility.Native.choose(player,npc,dialogId,optionId);callback.cancel();
    }
}
