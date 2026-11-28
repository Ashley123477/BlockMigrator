package com.ashley.crimeadditions.compat.mixin;

import com.ashley.crimeadditions.compat.FlashNpcCompatibility;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import noppes.npcs.controllers.data.Dialog;
import noppes.npcs.entity.EntityNPCInterface;
import noppes.npcs.packets.Packets;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

/** Keep native bookkeeping, but replace ID-only GUI packets with the owned presentation. */
@Pseudo
@Mixin(targets="noppes.npcs.NoppesUtilServer",remap=false)
public abstract class FlashNpcDialogMixin {
    @Redirect(method="openDialog",at=@At(value="INVOKE",target="Lnoppes/npcs/packets/Packets;send(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;)V"))
    private static void presentation(ServerPlayer recipient,CustomPacketPayload packet,Player player,EntityNPCInterface npc,Dialog dialog) {
        if(npc.getPersistentData().contains(FlashNpcCompatibility.MARKER)&&dialog.title.startsWith("crimeadditions:flashnpc:v")&&packet instanceof noppes.npcs.packets.client.PacketDialog)return;
        Packets.send(recipient,packet);
    }
}
