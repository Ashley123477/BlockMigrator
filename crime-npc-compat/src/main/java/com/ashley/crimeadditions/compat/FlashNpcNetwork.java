package com.ashley.crimeadditions.compat;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Native ID-only packets cannot convey a per-player dialogue presentation. */
@EventBusSubscriber(modid="crimeadditions")
public final class FlashNpcNetwork {
    public record Geometry(int entityId,CompoundTag data) implements CustomPacketPayload {
        public static final Type<Geometry> TYPE=new Type<>(ResourceLocation.parse("crimeadditions:npc_geometry"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Geometry> CODEC=StreamCodec.of((b,v)->{b.writeInt(v.entityId);b.writeNbt(v.data);},b->new Geometry(b.readInt(),b.readNbt()));
        @Override public Type<Geometry> type(){return TYPE;}
    }
    public record EditorRequest(int entityId,java.util.UUID npc) implements CustomPacketPayload {
        public static final Type<EditorRequest> TYPE=new Type<>(ResourceLocation.parse("crimeadditions:npc_editor_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf,EditorRequest> CODEC=StreamCodec.of((b,v)->{b.writeInt(v.entityId);b.writeUUID(v.npc);},b->new EditorRequest(b.readInt(),b.readUUID()));
        @Override public Type<EditorRequest> type(){return TYPE;}
    }
    public record EditorSave(java.util.UUID npc,java.util.UUID token,long revision,byte[] data) implements CustomPacketPayload {
        public static final Type<EditorSave> TYPE=new Type<>(ResourceLocation.parse("crimeadditions:npc_editor_save"));
        public static final StreamCodec<RegistryFriendlyByteBuf,EditorSave> CODEC=StreamCodec.of((b,v)->{b.writeUUID(v.npc);b.writeUUID(v.token);b.writeLong(v.revision);b.writeByteArray(v.data);},b->new EditorSave(b.readUUID(),b.readUUID(),b.readLong(),b.readByteArray(FlashNpcEditorData.MAX_BYTES)));
        @Override public Type<EditorSave> type(){return TYPE;}
    }
    public record EditorState(java.util.UUID npc,java.util.UUID token,long revision,byte[] data,String error) implements CustomPacketPayload {
        public static final Type<EditorState> TYPE=new Type<>(ResourceLocation.parse("crimeadditions:npc_editor_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf,EditorState> CODEC=StreamCodec.of((b,v)->{b.writeUUID(v.npc);b.writeUUID(v.token);b.writeLong(v.revision);b.writeByteArray(v.data);b.writeUtf(v.error,240);},b->new EditorState(b.readUUID(),b.readUUID(),b.readLong(),b.readByteArray(FlashNpcEditorData.MAX_BYTES),b.readUtf(240)));
        @Override public Type<EditorState> type(){return TYPE;}
    }
    public record SkinPack(byte[] data) implements CustomPacketPayload {
        public static final Type<SkinPack> TYPE=new Type<>(ResourceLocation.parse("crimeadditions:flashnpc_skins"));
        public static final StreamCodec<RegistryFriendlyByteBuf,SkinPack> CODEC=StreamCodec.of(
            (buffer,value)->buffer.writeByteArray(value.data),
            buffer->new SkinPack(buffer.readByteArray(FlashNpcSkinData.MAX_PACK)));
        @Override public Type<SkinPack> type(){return TYPE;}
    }
    public record Presentation(int entityId,CompoundTag dialog) implements CustomPacketPayload {
        public static final Type<Presentation> TYPE=new Type<>(ResourceLocation.parse("crimeadditions:flashnpc_presentation"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Presentation> CODEC=StreamCodec.of(
            (buffer,value)->{buffer.writeInt(value.entityId);buffer.writeNbt(value.dialog);},
            buffer->new Presentation(buffer.readInt(),buffer.readNbt()));
        @Override public Type<Presentation> type(){return TYPE;}
    }
    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
        if(!ModList.get().isLoaded("customnpcs"))return;
        event.registrar("2").playToClient(Presentation.TYPE,Presentation.CODEC,
            (payload,context)->context.enqueueWork(()->Client.open(payload)));
        event.registrar("2").playToClient(SkinPack.TYPE,SkinPack.CODEC,
            (payload,context)->context.enqueueWork(()->FlashNpcClient.installServerSkins(payload.data)));
        event.registrar("2").playToServer(EditorRequest.TYPE,EditorRequest.CODEC,
            (payload,context)->context.enqueueWork(()->{if(context.player() instanceof ServerPlayer player)FlashNpcEditor.request(player,payload);}));
        event.registrar("2").playToServer(EditorSave.TYPE,EditorSave.CODEC,
            (payload,context)->context.enqueueWork(()->{if(context.player() instanceof ServerPlayer player)FlashNpcEditor.save(player,payload);}));
        event.registrar("2").playToClient(EditorState.TYPE,EditorState.CODEC,
            (payload,context)->context.enqueueWork(()->FlashNpcEditorClient.receive(payload)));
        event.registrar("2").playToClient(Geometry.TYPE,Geometry.CODEC,
            (payload,context)->context.enqueueWork(()->Client.geometry(payload)));
    }
    public static void send(ServerPlayer player,int entityId,CompoundTag dialog) {
        PacketDistributor.sendToPlayer(player,new Presentation(entityId,dialog));
    }
    private static final class Client {
        static void geometry(Geometry payload){var minecraft=net.minecraft.client.Minecraft.getInstance();if(minecraft.level==null||payload.data==null)return;var entity=minecraft.level.getEntity(payload.entityId);if(entity instanceof noppes.npcs.entity.EntityNPCInterface npc){npc.getPersistentData().put("crimeadditions:flashnpc_geometry",payload.data.copy());npc.refreshDimensions();}}
        static void open(Presentation payload) {
            var minecraft=net.minecraft.client.Minecraft.getInstance();
            if(minecraft.level==null||minecraft.player==null||payload.dialog==null)return;
            var entity=minecraft.level.getEntity(payload.entityId);
            if(!(entity instanceof noppes.npcs.entity.EntityNPCInterface npc))return;
            var dialog=new noppes.npcs.controllers.data.Dialog(null);
            dialog.readNBT(minecraft.level.registryAccess(),payload.dialog);
            if(!dialog.title.startsWith("crimeadditions:flashnpc:v2:")&&!dialog.title.startsWith("crimeadditions:flashnpc:v3:"))return;
            noppes.npcs.packets.client.PacketDialog.openDialog(dialog,npc,minecraft.player);
            if(payload.dialog.contains("CrimeAdditionsPresentation"))FlashNpcClient.applyPresentation(minecraft.screen,payload.dialog.getCompound("CrimeAdditionsPresentation"));else FlashNpcClient.applyPresentation(minecraft.screen);
        }
    }
}
