package com.ashley.npcverification;
import java.nio.file.*;
import java.util.*;
import com.ashley.crimeadditions.compat.FlashNpcCompatibility;
import net.minecraft.server.MinecraftServer;
import net.minecraft.core.BlockPos;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.bus.api.SubscribeEvent;

/** Load the actual placed Hank through the engine's entity-join event, not a direct recovery call. */
@EventBusSubscriber(modid="npcverification")
public final class GeometryJoinChecks {
    static MinecraftServer server;static int ticks;static boolean complete;
    public static void run(MinecraftServer s){server=s;s.overworld().getChunkAt(new BlockPos(-299,78,923));}
    @SubscribeEvent public static void tick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post e)throws Exception {
        if(server==null||complete||++ticks<60)return;
        var entity=server.overworld().getEntity(UUID.fromString("55309ed8-f269-48ca-87af-96700a5f81f8"));
        if(entity==null&&ticks<600)return;
        try {
            GeometryRuntimeChecks.check(entity instanceof noppes.npcs.entity.EntityNPCInterface,"Actual placed Hank did not load");
            var npc=(noppes.npcs.entity.EntityNPCInterface)entity;var marker=npc.getPersistentData().getCompound(FlashNpcCompatibility.MARKER);
            GeometryRuntimeChecks.check(npc.display.getSkinUrl().equals(FlashNpcCompatibility.Native.HANK_SKIN),"Entity join did not recover Hank's skin");
            GeometryRuntimeChecks.check(marker.getCompound("source").getString("texture").isEmpty(),"Original placed source changed");
            GeometryRuntimeChecks.check(marker.getBoolean("hankSkinTemplateChecked")&&marker.contains("hankSkinRecoveryTemplate"),"Recovery provenance missing");
            var save=new net.minecraft.nbt.CompoundTag();npc.save(save);GeometryRuntimeChecks.check(save.getString("SkinUrl").equals(FlashNpcCompatibility.Native.HANK_SKIN),"Actual placed Hank save lost skin");
            Files.writeString(Path.of(System.getProperty("npc.root")).resolve("outputs/geometry-hank-20261009/placed-hank-verification.json"),new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(Map.of("passed",true,"actualPlacedNpcLoaded",true,"realEntityJoinEvent",true,"nativeSkinSave",true,"uuid",entity.getUUID().toString(),"originalPlacedSkinStillEmpty",true)));
        }finally{complete=true;server.halt(false);}
    }
}
