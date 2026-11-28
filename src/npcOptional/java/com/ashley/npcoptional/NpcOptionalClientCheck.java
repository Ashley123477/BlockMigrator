package com.ashley.npcoptional;
import java.nio.file.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
@EventBusSubscriber(modid="npcoptionalcheck",value=Dist.CLIENT)
public final class NpcOptionalClientCheck {
    static boolean done;
    @SubscribeEvent public static void tick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event)throws Exception {
        if(done)return;
        var minecraft=net.minecraft.client.Minecraft.getInstance();
        if(!(minecraft.screen instanceof net.minecraft.client.gui.screens.TitleScreen)&&!(minecraft.screen instanceof net.minecraft.client.gui.screens.AccessibilityOnboardingScreen))return;
        if(net.neoforged.fml.ModList.get().isLoaded("customnpcs")||net.neoforged.fml.ModList.get().isLoaded("blockmigrator"))throw new IllegalStateException("Excluded mods loaded");
        Class.forName("com.ashley.crimeadditions.compat.FlashNpcClient").getDeclaredMethods();
        Class.forName("com.ashley.crimeadditions.compat.FlashNpcEditorClient").getDeclaredMethods();
        if(com.ashley.crimeadditions.compat.FlashNpcEditorClient.button(minecraft.screen)!=null)throw new IllegalStateException("Editor appeared without CustomNPCs");
        com.ashley.crimeadditions.compat.FlashNpcClient.tick(event);
        Files.writeString(Path.of(System.getProperty("npc.root"),"reports/flashnpcs-20261007/runtime-optional-client-absence.json"),"{\"passed\":true,\"customnpcsLoaded\":false,\"blockmigratorLoaded\":false,\"test\":\"Isolated client reached main menu; client adapter methods linked and guarded tick passed without CustomNPCs\"}\n");
        done=true;minecraft.stop();
    }
}
