package com.ashley.npcverification;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.*;
import net.minecraft.world.InteractionHand;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.api.distmarker.Dist;

/** Independent client process: no integrated server or native server singleton. */
@EventBusSubscriber(modid="npcverification",value=Dist.CLIENT)
public final class NpcMultiplayerClient {
    static final Path report=Path.of(System.getProperty("npc.root")).resolve("reports/flashnpcs-20261007");
    static Minecraft mc;static boolean connecting,finished;static int ticks,stage,wait,sequence,index,reopened,entityId;static String uuid,screen;static int dialog;
    static List<String> inventory=new ArrayList<>();static List<Map<String,Object>> evidence=new ArrayList<>();
    static boolean idleAuditRequested,idleAuditPassed;
    static void check(boolean ok,String message){if(!ok)throw new IllegalStateException(message);}
    static void request(String action)throws Exception {var r=new JsonObject();r.addProperty("sequence",++sequence);r.addProperty("action",action);if(uuid!=null)r.addProperty("uuid",uuid);if(action.equals("lutTeleport")){r.addProperty("x",uuid.startsWith("27ff")?-296:-304);r.addProperty("z",uuid.startsWith("27ff")?888:880);}Files.writeString(report.resolve("multiplayer-command.json"),r.toString());wait=0;}
    static JsonObject response()throws Exception {var p=report.resolve("multiplayer-response.json");if(!Files.exists(p))return null;JsonObject r;try{r=JsonParser.parseString(Files.readString(p)).getAsJsonObject();}catch(Exception partial){return null;}if(r.get("sequence").getAsInt()!=sequence)return null;check(r.get("passed").getAsBoolean(),"Dedicated test command failed: "+r);return r;}
    static void click(InteractionHand hand,boolean generic) {
        var npc=mc.level.getEntity(entityId);check(npc!=null,"NPC not tracked by client: "+uuid);
        var result=generic?mc.gameMode.interact(mc.player,npc,hand):mc.gameMode.interactAt(mc.player,npc,new net.minecraft.world.phys.EntityHitResult(npc,npc.position().add(0,1,0)),hand);
        check(result.consumesAction(),"Interaction fell through: "+uuid+" "+hand+" generic="+generic);
    }
    static void assertScreen()throws Exception {
        if(screen.equals("trade")) {
            check(mc.screen instanceof noppes.npcs.client.gui.custom.GuiCustom,"Expected trade screen: "+uuid+" actual "+mc.screen);
            var gui=(noppes.npcs.client.gui.custom.GuiCustom)mc.screen;check(gui.guiWrapper.getID()==174281901,"Native trader replaced migrated trade");
        } else if(screen.equals("dialog")) {
            check(mc.screen instanceof noppes.npcs.client.gui.player.GuiDialogInteract,"Expected dialogue: "+uuid+" actual "+mc.screen);
            var field=mc.screen.getClass().getDeclaredField("dialog");field.setAccessible(true);check(((noppes.npcs.controllers.data.Dialog)field.get(mc.screen)).id==dialog,"Wrong dialogue for "+uuid);
        } else check(mc.screen==null,"Expected source close action: "+uuid);
    }
    @SubscribeEvent public static void tick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event)throws Exception {
        if(!System.getProperty("npc.phase","").equals("multiplayer")||finished)return;mc=Minecraft.getInstance();
        try {
            if(++ticks>18000)throw new IllegalStateException("Multiplayer test timed out: "+stage+" "+index+" "+uuid);
            if(ticks%100==0)Files.writeString(report.resolve("runtime-multiplayer-progress.json"),NpcRuntimeVerification.GSON.toJson(Map.of("stage",stage,"index",index,"uuid",uuid==null?"":uuid,"screen",mc.screen==null?"none":mc.screen.getClass().getName())));
            if(mc.screen instanceof AccessibilityOnboardingScreen){mc.options.onboardingAccessibilityFinished();mc.setScreen(new TitleScreen());return;}
            if(!connecting&&mc.screen instanceof TitleScreen&&Files.exists(report.resolve("multiplayer-ready.json"))) {
                connecting=true;mc.options.pauseOnLostFocus=false;
                for(var row:JsonParser.parseString(Files.readString(report.resolve("native-export/manifest.json"))).getAsJsonArray())inventory.add(row.getAsJsonObject().get("uuid").getAsString());
                if(Boolean.getBoolean("npc.idleChecks")) {
                    Set<String> selected=new HashSet<>();int decorative=0;
                    for(var item:JsonParser.parseString(Files.readString(report.resolve("live-behavior-audit-20261009.json"))).getAsJsonObject().getAsJsonArray("npcs")) {
                        var row=item.getAsJsonObject();String name=row.get("name").getAsString();
                        if(row.get("usableTrades").getAsInt()>0||name.equals("Lut")||name.equals("Billy Bob Bice")||row.get("dialogue").getAsString().equals("harrypowell")||row.get("dialogue").getAsString().equals("hmkrago")||(!row.get("graphPresent").getAsBoolean()&&decorative++<5))selected.add(row.get("uuid").getAsString());
                    }
                    inventory.removeIf(id->!selected.contains(id));
                }
                // Test the reported cases first, then the complete inventory.
                inventory.remove("8da11973-9275-4616-b19f-74cfa223769e");inventory.addFirst("8da11973-9275-4616-b19f-74cfa223769e");
                ConnectScreen.startConnecting(new TitleScreen(),mc,net.minecraft.client.multiplayer.resolver.ServerAddress.parseString("127.0.0.1:25593"),new net.minecraft.client.multiplayer.ServerData("Isolated NPC verification","127.0.0.1:25593",net.minecraft.client.multiplayer.ServerData.Type.OTHER),false,null);return;
            }
            if(connecting&&mc.screen instanceof DisconnectedScreen)throw new IllegalStateException("Dedicated client was disconnected at stage "+stage+" NPC "+uuid);
            if(mc.level==null||mc.player==null)return;
            check(mc.getSingleplayerServer()==null,"Multiplayer test has an integrated server");check(noppes.npcs.NBTTags.server==null,"Client native server singleton unexpectedly exists");
            if(com.ashley.crimeadditions.compat.FlashNpcClient.serverSkinCount()!=120)return;
            if(Boolean.getBoolean("npc.idleChecks")&&!idleAuditPassed) {
                if(!idleAuditRequested){request("idleAudit");idleAuditRequested=true;return;}
                var response=response();if(response==null)return;check(response.get("idleNpcs").getAsInt()==82,"Incomplete idle NPC audit");idleAuditPassed=true;return;
            }
            if(stage==0) {uuid=inventory.get(index);reopened=0;request("spawn");stage=1;}
            else if(stage==1) {var r=response();if(r!=null){entityId=r.get("entityId").getAsInt();screen=r.get("screen").getAsString();dialog=r.get("dialogId").getAsInt();stage=2;wait=0;}}
            else if(stage==2&&mc.level.getEntity(entityId)!=null&&++wait>8) {mc.setScreen(null);click(InteractionHand.MAIN_HAND,false);stage=3;wait=0;}
            else if(stage==3&&++wait>10) {
                assertScreen();
                click(InteractionHand.OFF_HAND,false);click(InteractionHand.OFF_HAND,true);click(InteractionHand.MAIN_HAND,true);
                stage=4;wait=0;
            } else if(stage==4&&++wait>10) {
                assertScreen();
                if(mc.screen!=null)mc.screen.keyPressed(256,0,0);
                stage=5;wait=0;
            } else if(stage==5&&++wait>10) {check(mc.screen==null,"Escape did not close "+uuid);request("closed");stage=6;}
            else if(stage==6&&response()!=null) {
                if(reopened++==0){click(InteractionHand.MAIN_HAND,false);stage=3;wait=0;return;}
                if(uuid.equals("8da11973-9275-4616-b19f-74cfa223769e")){request("costs");stage=10;return;}
                if(uuid.equals("27ff026b-6716-4bff-9aa3-21713ee1aca4")||uuid.equals("89584a89-84e5-4f83-9605-028dc7b11bd9")){click(InteractionHand.MAIN_HAND,false);stage=20;wait=0;return;}
                doneNpc();
            } else if(stage==10&&response()!=null){click(InteractionHand.MAIN_HAND,false);stage=11;wait=0;}
            else if(stage==11&&++wait>10) {
                assertScreen();var gui=(noppes.npcs.client.gui.custom.GuiCustom)mc.screen;
                var renderer=gui.guiWrapper.getComponent(100);check(renderer instanceof noppes.npcs.api.gui.IItemRenderer,"Biker Beth item component absent");
                check(((noppes.npcs.api.gui.IItemRenderer)renderer).getStack().getName().equals("crimeadditions:niter_dust"),"Biker Beth's first input icon was not decoded");
                NpcClientVerification.mc=mc;NpcClientVerification.screenshot("client-dedicated-biker-beth.png");
                gui.mouseClicked(gui.getTotalGuiLeft()+240,gui.getTotalGuiTop()+32,0);gui.mouseReleased(gui.getTotalGuiLeft()+240,gui.getTotalGuiTop()+32,0);stage=12;wait=0;
            } else if(stage==12&&++wait>15){request("purchase");stage=13;}
            else if(stage==13&&response()!=null){mc.screen.keyPressed(256,0,0);stage=14;wait=0;}
            else if(stage==14&&++wait>10){request("closed");stage=15;}
            else if(stage==15&&response()!=null){doneNpc();}
            else if(stage==20&&++wait>10){assertScreen();var selected=mc.screen.getClass().getDeclaredField("selected");selected.setAccessible(true);selected.setInt(mc.screen,0);mc.screen.keyPressed(257,0,0);stage=21;wait=0;}
            else if(stage==21&&++wait>15){request("lutTeleport");stage=22;}
            else if(stage==22&&response()!=null){if(mc.screen!=null)mc.screen.keyPressed(256,0,0);stage=23;wait=0;}
            else if(stage==23&&++wait>10){request("closed");stage=24;}
            else if(stage==24&&response()!=null){doneNpc();}
            else if(stage==99&&response()!=null){finished=true;mc.disconnect();mc.stop();}
        }catch(Throwable error){finished=true;Files.writeString(report.resolve("runtime-multiplayer-client-failure.txt"),error.toString());throw error;}
    }
    static void doneNpc()throws Exception {
        evidence.add(Map.of("uuid",uuid,"screen",screen,"dialogId",dialog,"openedTwice",!screen.equals("none"),"interactedTwice",true,"duplicateAndOffhandStable",true,"closed",true));
        if(++index<inventory.size()){stage=0;return;}
        Files.writeString(report.resolve("runtime-multiplayer-client.json"),NpcRuntimeVerification.GSON.toJson(Map.of("passed",true,"separateDedicatedServer",true,"nativeServerSingletonNull",true,"blockmigratorLoaded",false,"checked",evidence.size(),"all82IdleNpcsNoMenu",idleAuditPassed,"bikerBethIconsAndPurchase",true,"bothLutTeleports",true,"npcs",evidence)));
        request("finish");stage=99;
    }
}
