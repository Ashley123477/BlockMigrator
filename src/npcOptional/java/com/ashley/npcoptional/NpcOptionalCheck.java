package com.ashley.npcoptional;
import java.nio.file.*;
import net.neoforged.fml.common.Mod;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
@Mod("npcoptionalcheck")
public final class NpcOptionalCheck {
    public NpcOptionalCheck(){net.minecraft.SharedConstants.IS_RUNNING_IN_IDE=false;System.setProperty("neoforge.enableGameTest","false");NeoForge.EVENT_BUS.register(this);}
    @SubscribeEvent public void before(net.neoforged.neoforge.event.server.ServerAboutToStartEvent event){net.minecraft.SharedConstants.IS_RUNNING_IN_IDE=false;System.setProperty("neoforge.enableGameTest","false");}
    @SubscribeEvent public void started(ServerStartedEvent event)throws Exception {
        if(net.neoforged.fml.ModList.get().isLoaded("customnpcs")||net.neoforged.fml.ModList.get().isLoaded("blockmigrator"))throw new IllegalStateException("Optional guard fixture loaded excluded mods");
        var entity=net.minecraft.world.entity.EntityType.PIG.create(event.getServer().overworld());
        entity.getPersistentData().put("crimeadditions:flashnpc",new net.minecraft.nbt.CompoundTag());
        com.ashley.crimeadditions.compat.FlashNpcCompatibility.tick(new net.neoforged.neoforge.event.tick.EntityTickEvent.Post(entity));
        Files.writeString(Path.of(System.getProperty("npc.root"),"reports/flashnpcs-20261007/runtime-optional-absence.json"),"{\"passed\":true,\"customnpcsLoaded\":false,\"blockmigratorLoaded\":false,\"test\":\"Blank isolated server startup, guarded marked-entity tick, normal shutdown\"}\n");
        event.getServer().halt(false);
    }
}
