package com.ashley.crimeadditions.compat;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Entry inside the existing wand, with server-supplied state rather than client NBT guesses. */
@EventBusSubscriber(modid="crimeadditions",value=Dist.CLIENT)
public final class FlashNpcEditorClient {
    private static Screen pendingParent;private static UUID pendingNpc;private static long requestedAt;
    private static final Map<Screen,Button> buttons=new WeakHashMap<>();
    private static Screen gui(Screen screen){return Native.gui(screen);}
    public static Button button(Screen screen){
        if(!ModList.get().isLoaded("customnpcs")||gui(screen)==null)return null;
        int[] bounds=Native.bounds(screen);if(bounds==null)return null;
        var button=buttons.computeIfAbsent(screen,s->Button.builder(Component.literal("Migrated NPC"),b->open(s)).bounds(bounds[0],bounds[1],134,20).build());button.setX(bounds[0]);button.setY(bounds[1]);return button;
    }
    @SubscribeEvent public static void init(ScreenEvent.Init.Post event){buttons.remove(event.getScreen());}
    @SubscribeEvent public static void render(ScreenEvent.Render.Post event){
        var b=button(event.getScreen());if(b==null)return;var g=event.getGuiGraphics();g.pose().pushPose();g.pose().translate(0,0,10000);b.render(g,event.getMouseX(),event.getMouseY(),event.getPartialTick());g.pose().popPose();
    }
    @SubscribeEvent public static void click(ScreenEvent.MouseButtonPressed.Pre event){
        var b=button(event.getScreen());if(b!=null&&b.isMouseOver(event.getMouseX(),event.getMouseY())&&event.getButton()==0){b.onPress();event.setCanceled(true);}
    }
    @SubscribeEvent public static void key(ScreenEvent.KeyPressed.Pre event){if(ModList.get().isLoaded("customnpcs")&&gui(event.getScreen())!=null&&event.getKeyCode()==77&&Screen.hasControlDown()){open(event.getScreen());event.setCanceled(true);}}
    public static void open(Screen screen){
        var found=gui(screen);if(found==null)return;var gui=(noppes.npcs.client.gui.util.GuiNPCInterface)found;
        gui.save();pendingParent=screen;pendingNpc=gui.npc.getUUID();requestedAt=System.currentTimeMillis();
        PacketDistributor.sendToServer(new FlashNpcNetwork.EditorRequest(gui.npc.getId(),gui.npc.getUUID()));
    }
    public static void receive(FlashNpcNetwork.EditorState state){
        var mc=Minecraft.getInstance();
        if(mc.screen instanceof FlashNpcEditorScreen editor&&editor.npcId.equals(state.npc())){editor.receive(state);return;}
        if(pendingParent==null||pendingNpc==null||!pendingNpc.equals(state.npc())||mc.screen!=pendingParent||System.currentTimeMillis()-requestedAt>30000)return;
        var parent=pendingParent;pendingParent=null;pendingNpc=null;
        if(!state.error().isEmpty()){if(mc.player!=null)mc.player.displayClientMessage(Component.literal(state.error()),false);return;}
        try{var nativeGui=(noppes.npcs.client.gui.util.GuiNPCInterface)parent;mc.setScreen(new FlashNpcEditorScreen(parent,nativeGui.npc.getId(),state.npc(),nativeGui.npc.display.getName(),state.token(),state.revision(),FlashNpcEditorData.decode(state.data())));}
        catch(Exception failure){if(mc.player!=null)mc.player.displayClientMessage(Component.literal("Could not open NPC editor: "+failure.getMessage()),false);}
    }
    @SubscribeEvent public static void logout(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event){pendingParent=null;pendingNpc=null;buttons.clear();}
    private static final class Native {
        static int[] bounds(Screen screen){var gui=(noppes.npcs.client.gui.util.GuiNPCInterface)screen;int x=Math.max(4,Math.min(screen.width-138,gui.guiLeft+(gui.imageWidth-134)/2)),bottom=gui.guiTop+Math.max(220,gui.imageHeight)+6;
            if(bottom+20<=screen.height-4)return new int[]{x,bottom};if(gui.guiTop-44>=4)return new int[]{x,gui.guiTop-44};
            int y=Math.max(4,Math.min(screen.height-24,gui.guiTop+80));if(gui.guiLeft>=142)return new int[]{gui.guiLeft-138,y};if(gui.guiLeft+gui.imageWidth+142<=screen.width)return new int[]{gui.guiLeft+gui.imageWidth+4,y};return null;
        }
        static Screen gui(Screen screen){
            if(!(screen instanceof noppes.npcs.client.gui.util.GuiNPCInterface gui)||gui.npc==null||gui.hasSubGui()||!screen.getClass().getName().startsWith("noppes.npcs.client.gui.mainmenu."))return null;
            var data=gui.npc.getPersistentData();return data.contains(FlashNpcCompatibility.MARKER)||data.contains("crimeadditions:flashnpc_geometry")?gui:null;
        }
    }
}
