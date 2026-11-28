package com.ashley.blockmigrator.mixin;

import com.ashley.blockmigrator.MigrationManager;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The single pre-decode hook.
 *
 * <p>{@code ChunkSerializer.read} is the only place where a serialized chunk becomes a
 * {@link ProtoChunk}. Its per-section loop decodes the block-state palette with
 * {@code BLOCK_STATE_CODEC.parse(NbtOps.INSTANCE, section.getCompound("block_states"))} — and only
 * then are individual {@code BlockState}s produced (unknown ids are silently replaced by
 * {@code Blocks.AIR} by the codec's partial fallback, destructively). Injecting at HEAD of
 * {@code read} therefore runs <em>before any palette is decoded</em>: the earliest point at which
 * the chunk's NBT is available and the latest point at which a rewrite can still be seen by the
 * vanilla decoder.
 *
 * <p>This is strictly earlier than NeoForge's {@code ChunkDataEvent.Load}, which fires near the
 * end of this method (after the ProtoChunk is built and entities/block entities processed) — by
 * then the palettes have already been decoded and unknown ids already collapsed to air.
 *
 * <p>The injection only forwards the NBT to {@link MigrationManager}; it never mutates anything
 * itself, never touches world state, and is a no-op (single volatile read) when no migration set
 * is published.
 */
@Mixin(ChunkSerializer.class)
public class ChunkSerializerMixin {
    @Inject(
            method =
                    "read(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/ai/village/poi/PoiManager;Lnet/minecraft/world/level/chunk/storage/RegionStorageInfo;Lnet/minecraft/world/level/ChunkPos;Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/world/level/chunk/ProtoChunk;",
            at = @At("HEAD"))
    private static void blockmigrator$onChunkNbtRead(
            ServerLevel level,
            PoiManager poiManager,
            RegionStorageInfo regionStorageInfo,
            ChunkPos pos,
            CompoundTag tag,
            CallbackInfoReturnable<ProtoChunk> cir) {
        if(MigrationManager.INSTANCE.onChunkNbtRead(level, pos, tag))tag.putBoolean("blockmigrator:save_converted_chunk",true);
    }
    @Inject(method="read",at=@At("RETURN"))
    private static void blockmigrator$persistConvertedChunk(ServerLevel level,PoiManager poiManager,
            RegionStorageInfo info,ChunkPos pos,CompoundTag tag,CallbackInfoReturnable<ProtoChunk> cir) {
        boolean changed=tag.getBoolean("blockmigrator:save_converted_chunk");
        tag.remove("blockmigrator:save_converted_chunk");
        if(changed && cir.getReturnValue()!=null)cir.getReturnValue().setUnsaved(true);
    }
}
