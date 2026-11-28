package com.ashley.crimeadditions.compat;

import java.nio.file.*;
import java.util.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** The world's private images are transmitted once on each login, independently of BlockMigrator. */
@EventBusSubscriber(modid="crimeadditions")
public final class FlashNpcSkins {
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(FlashNpcSkins.class);
    private static final Map<MinecraftServer,byte[]> packs=new WeakHashMap<>();
    @SubscribeEvent public static void start(ServerStartedEvent event) {
        if(!ModList.get().isLoaded("customnpcs"))return;
        var server=event.getServer();Path folder=server.getWorldPath(LevelResource.ROOT).resolve("flashnpc-skins");
        if(!Files.exists(folder.resolve("manifest.json"))) {
            LOG.info("[FlashNPC skins] No server archive at {}; clients can still use their local archive",folder);return;
        }
        try {
            var assets=FlashNpcSkinData.readFolder(folder);byte[] raw=FlashNpcSkinData.encode(assets);packs.put(server,raw);
            LOG.info("[FlashNPC skins] Ready to send {} archived URL skins and source fallback ({} bytes) from {}",assets.size()-1,raw.length,folder);
        }catch(Exception error){LOG.error("[FlashNPC skins] Server archive is invalid; automatic skin delivery is disabled",error);}
    }
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if(!(event.getEntity() instanceof ServerPlayer player)||!ModList.get().isLoaded("customnpcs"))return;
        byte[] raw=packs.get(player.getServer());
        if(raw!=null)PacketDistributor.sendToPlayer(player,new FlashNpcNetwork.SkinPack(raw));
    }
    @SubscribeEvent public static void stop(ServerStoppedEvent event){packs.remove(event.getServer());}
}
