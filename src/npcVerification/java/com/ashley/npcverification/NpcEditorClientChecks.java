package com.ashley.npcverification;
import com.ashley.crimeadditions.compat.*;
import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.world.InteractionHand;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
@EventBusSubscriber(modid="npcverification",value=Dist.CLIENT)
public final class NpcEditorClientChecks {
    static final Path out=Path.of(System.getProperty("npc.root")).resolve("outputs/npc-wand-editor-20261009");
    static Minecraft mc;static int ticks,stage,wait,sequence,entityId,tradeTestPage;static UUID npcId;static boolean connecting,done;static List<String> passed=new ArrayList<>();
    static void check(boolean ok,String why){if(!ok)throw new IllegalStateException(why);}
    static void request(String action)throws Exception{var r=new JsonObject();r.addProperty("sequence",++sequence);r.addProperty("action",action);Files.writeString(out.resolve("editor-command.json"),r.toString());wait=0;}
    static JsonObject response()throws Exception{var p=out.resolve("editor-response.json");if(!Files.exists(p))return null;JsonObject r;try{r=JsonParser.parseString(Files.readString(p)).getAsJsonObject();}catch(Exception partial){return null;}if(r.get("sequence").getAsInt()!=sequence)return null;check(r.get("passed").getAsBoolean(),"Server command failed: "+r);return r;}
    static Object field(Object o,String name)throws Exception{var f=o.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(o);}
    static void click(double x,double y){var s=mc.screen;if(s instanceof FlashNpcEditorCanvas canvas){x=canvas.screenX(x);y=canvas.screenY(y);}s.mouseClicked(x,y,0);s.mouseReleased(x,y,0);}
    static void button(String title){var s=mc.screen;var widget=s.children().stream().filter(w->w instanceof Button b&&b.getMessage().getString().equals(title)).findFirst().orElseThrow(()->new IllegalStateException("Button missing: "+title+" / "+s));var b=(Button)widget;click(b.getX()+b.getWidth()/2.0,b.getY()+10);}
    static void buttonStarts(String prefix){var s=mc.screen;var b=(Button)s.children().stream().filter(w->w instanceof Button button&&button.getMessage().getString().startsWith(prefix)).findFirst().orElseThrow(()->new IllegalStateException("Button prefix missing: "+prefix));click(b.getX()+10,b.getY()+10);}
    static MultiLineEditBox text(int y){return (MultiLineEditBox)mc.screen.children().stream().filter(w->w instanceof MultiLineEditBox b&&b.getY()==y).findFirst().orElseThrow();}
    static EditBox edit(int y){return (EditBox)mc.screen.children().stream().filter(w->w instanceof EditBox b&&b.getY()==y).findFirst().orElseThrow();}
    static void wand(){mc.setScreen(null);var npc=mc.level.getEntity(entityId);check(npc!=null,"NPC missing on client");mc.gameMode.interact(mc.player,npc,InteractionHand.MAIN_HAND);wait=0;}
    static void interaction(){mc.setScreen(null);mc.gameMode.interact(mc.player,mc.level.getEntity(entityId),InteractionHand.MAIN_HAND);wait=0;}
    static void openEditor(){check(mc.screen instanceof noppes.npcs.client.gui.util.GuiNPCInterface,"Wand did not open native editor: "+mc.screen);var b=FlashNpcEditorClient.button(mc.screen);check(b!=null,"Migrated NPC entry missing from wand");var e=new net.neoforged.neoforge.client.event.ScreenEvent.MouseButtonPressed.Pre(mc.screen,b.getX()+10,b.getY()+10,0);NeoForge.EVENT_BUS.post(e);check(e.isCanceled(),"Native wand overlay did not capture click");wait=0;}
    static String pendingShot;static Screen shotScreen;
    static void screenshot(String name)throws Exception{pendingShot=name;shotScreen=mc.screen;}
    @SubscribeEvent public static void render(net.neoforged.neoforge.client.event.ScreenEvent.Render.Post event)throws Exception{if(pendingShot==null||event.getScreen()!=shotScreen)return;event.getGuiGraphics().flush();net.minecraft.client.Screenshot.takeScreenshot(mc.getMainRenderTarget()).writeToFile(out.resolve(pendingShot));pendingShot=null;shotScreen=null;}
    static void choice(int index)throws Exception{var f=mc.screen.getClass().getDeclaredField("selected");f.setAccessible(true);f.setInt(mc.screen,index);mc.screen.keyPressed(257,0,0);wait=0;}
    static JsonObject presentation()throws Exception{var d=(noppes.npcs.controllers.data.Dialog)field(mc.screen,"dialog");if(d.title.startsWith("crimeadditions:flashnpc:v3:")){var f=Class.forName("com.ashley.crimeadditions.compat.FlashNpcClient$Native").getDeclaredField("presentations");f.setAccessible(true);var tag=(net.minecraft.nbt.CompoundTag)((Map<?,?>)f.get(null)).get(mc.screen);check(tag!=null,"Dialogue presentation metadata missing");var result=new JsonObject();var lines=new JsonArray();var saved=tag.getList("lines",10);for(int i=0;i<saved.size();i++){var line=new JsonObject();line.addProperty("text",saved.getCompound(i).getString("text"));lines.add(line);}result.add("lines",lines);return result;}return JsonParser.parseString(new String(Base64.getDecoder().decode(d.title.substring("crimeadditions:flashnpc:v2:".length())),java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();}
    @SubscribeEvent public static void tick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event)throws Exception{
        if(!System.getProperty("npc.phase","").startsWith("editor-client")||done)return;mc=Minecraft.getInstance();
        try{
            if(++ticks>14000)throw new IllegalStateException("NPC editor client timed out at "+stage+" screen="+mc.screen);if(ticks%50==0)Files.writeString(out.resolve("client-progress.json"),new Gson().toJson(Map.of("stage",stage,"ticks",ticks,"screen",mc.screen==null?"none":mc.screen.getClass().getName())));
            if(mc.screen instanceof AccessibilityOnboardingScreen){mc.options.onboardingAccessibilityFinished();mc.setScreen(new TitleScreen());return;}
            if(!connecting&&mc.screen instanceof TitleScreen&&Files.exists(out.resolve("editor-ready.json"))){connecting=true;mc.options.pauseOnLostFocus=false;mc.options.guiScale().set(2);mc.resizeDisplay();ConnectScreen.startConnecting(new TitleScreen(),mc,net.minecraft.client.multiplayer.resolver.ServerAddress.parseString("127.0.0.1:25594"),new net.minecraft.client.multiplayer.ServerData("NPC editor verification","127.0.0.1:25594",net.minecraft.client.multiplayer.ServerData.Type.OTHER),false,null);return;}
            if(stage==31&&response()!=null){done=true;mc.stop();return;}
            boolean nameCheck=System.getProperty("npc.phase").equals("editor-client-name");if(nameCheck&&stage==4&&response()!=null){done=true;mc.stop();return;}
            if(connecting&&mc.screen instanceof DisconnectedScreen)throw new IllegalStateException("Disconnected at "+stage);if(mc.level==null||mc.player==null)return;
            check(mc.getSingleplayerServer()==null&&noppes.npcs.NBTTags.server==null,"Editor test is not an independent client");
            if(nameCheck){if(stage==0){request("nativeName");stage=1;}else if(stage==1){var r=response();if(r!=null){entityId=r.get("entityId").getAsInt();npcId=UUID.fromString(r.get("uuid").getAsString());if(mc.level.getEntity(entityId)==null||++wait<20)return;wand();stage=2;}}else if(stage==2&&mc.screen instanceof noppes.npcs.client.gui.mainmenu.GuiNpcDisplay gui&&++wait>10){var nameField=gui.getTextField(0);nameField.setValue("Wand-maintained Lut");gui.unFocused(nameField);gui.save();gui.onClose();stage=3;wait=0;}else if(stage==3&&++wait>20){request("nativeNameSaved");stage=4;}return;}
            if(stage==0){request("lut");stage=1;}
            else if(stage==1){var r=response();if(r!=null){entityId=r.get("entityId").getAsInt();npcId=UUID.fromString(r.get("uuid").getAsString());if(mc.level.getEntity(entityId)==null||++wait<20)return;wand();stage=2;}}
            else if(stage==2&&mc.screen instanceof noppes.npcs.client.gui.util.GuiNPCInterface&&++wait>10){screenshot("wand-entry.png");stage=201;}
            else if(stage==201&&Files.exists(out.resolve("wand-entry.png"))){openEditor();stage=3;}
            else if(stage==3&&mc.screen instanceof FlashNpcEditorScreen){text(116).setValue("Wand-edited greeting");text(196).setValue("漢".repeat(16000));button("yes");buttonStarts("Action:");stage=4;}
            else if(stage==4&&mc.screen!=null&&mc.screen.getClass().getName().endsWith("$ActionForm")){edit(105).setValue("17");edit(162).setValue("121");edit(219).setValue("0");button("Apply action");button("★ init");button("New choice");text(116).setValue("A new exit");text(196).setValue("漢".repeat(8000));button("★ init");screenshot("dialogue-editor.png");button("Save changes");stage=5;wait=0;}
            else if(stage==5&&mc.screen instanceof FlashNpcEditorScreen editor&&(long)field(editor,"revision")==1&&Files.exists(out.resolve("dialogue-editor.png"))){
                // A stale real save packet must leave the current draft intact.
                text(116).setValue("Draft preserved after rejected stale save");var data=((net.minecraft.nbt.CompoundTag)field(editor,"data")).copy();PacketDistributor.sendToServer(new FlashNpcNetwork.EditorSave(npcId,(UUID)field(editor,"token"),0,FlashNpcEditorData.encode(data)));stage=6;wait=0;
            }
            else if(stage==6&&mc.screen instanceof FlashNpcEditorScreen editor&&++wait>15){check(((String)field(editor,"status")).contains("Another editor saved"),"Stale save not rejected by server");check(text(116).getValue().equals("Draft preserved after rejected stale save"),"Rejected save discarded draft");button("Reload");button("Discard changes");stage=7;wait=0;}
            else if(stage==7&&mc.screen instanceof FlashNpcEditorScreen&&++wait>15){check(text(116).getValue().equals("Wand-edited greeting"),"Reload did not fetch server's authoritative dialogue");passed.add("Real wand entry, editor request/save packets, stale-save rejection and draft-preserving reload");request("lutSaved");stage=8;}
            else if(stage==8&&response()!=null&&++wait>10){button("Back to wand");mc.screen.onClose();interaction();stage=9;}
            else if(stage==9&&mc.screen instanceof noppes.npcs.client.gui.player.GuiDialogInteract&&++wait>10){check(presentation().getAsJsonArray("lines").get(0).getAsJsonObject().get("text").getAsString().equals("Wand-edited greeting"),"Runtime ignored edited dialogue text");var dialog=(noppes.npcs.controllers.data.Dialog)field(mc.screen,"dialog");check(dialog.options.size()==3,"Added choice absent from runtime presentation");choice(0);stage=10;}
            else if(stage==10&&++wait>15){request("teleported");stage=11;}
            else if(stage==11&&response()!=null&&++wait>10){wand();stage=12;}
            else if(stage==12&&mc.screen instanceof noppes.npcs.client.gui.util.GuiNPCInterface&&++wait>10){openEditor();stage=13;}
            else if(stage==13&&mc.screen instanceof FlashNpcEditorScreen){button("Behaviour");button("Preserve migrated AI: ON");button("Return to origin: ON");buttonStarts("Pose:");button("native");mc.options.guiScale().set(3);mc.resizeDisplay();stage=14;wait=0;}
            else if(stage==14&&mc.screen instanceof FlashNpcEditorScreen&&++wait>8){screenshot("behaviour-editor-scale3.png");button("Save changes");stage=15;}
            else if(stage==15&&mc.screen instanceof FlashNpcEditorScreen editor&&(long)field(editor,"revision")==2){request("behaviourSaved");stage=16;}
            else if(stage==16&&response()!=null){check(mc.level.getEntity(entityId).getPersistentData().getCompound("crimeadditions:flashnpc_geometry").getBoolean("nativePose"),"Behaviour change did not sync to tracked client");passed.add("Changed text/options/teleport run through real dialogue packets; native AI and pose controls are released");button("Back to wand");mc.screen.onClose();request("shop");stage=17;}
            else if(stage==17){var r=response();if(r!=null){entityId=r.get("entityId").getAsInt();npcId=UUID.fromString(r.get("uuid").getAsString());if(mc.level.getEntity(entityId)==null||++wait<15)return;mc.options.guiScale().set(2);mc.resizeDisplay();wand();stage=18;}}
            else if(stage==18&&mc.screen instanceof noppes.npcs.client.gui.util.GuiNPCInterface&&++wait>10){openEditor();stage=19;}
            else if(stage==19&&mc.screen instanceof FlashNpcEditorScreen){button("Trades");for(int i=0;i<6;i++){int x=i<3?185+i*54:429+(i-3)*54;click(x+23,104);click(199+i*32,318);}screenshot("trade-editor.png");button("Save changes");stage=20;}
            else if(stage==20&&mc.screen instanceof FlashNpcEditorScreen editor&&(long)field(editor,"revision")==1){request("shopSaved");stage=21;}
            else if(stage==21&&response()!=null&&++wait>10){button("Back to wand");mc.screen.onClose();interaction();stage=22;}
            else if(stage==22&&mc.screen instanceof noppes.npcs.client.gui.custom.GuiCustom gui&&++wait>10){check(!FlashNpcClient.tradeTooltipStack(gui,gui.getTotalGuiLeft()+10,gui.getTotalGuiTop()+28).isEmpty(),"Edited cost tooltip absent");check(FlashNpcClient.tradeTooltipStack(gui,gui.getTotalGuiLeft()+10,gui.getTotalGuiTop()+28).getHoverName().getString().equals("Editor cost token"),"Edited trade lost tooltip metadata");gui.mouseClicked(gui.getTotalGuiLeft()+240,gui.getTotalGuiTop()+32,0);gui.mouseReleased(gui.getTotalGuiLeft()+240,gui.getTotalGuiTop()+32,0);stage=23;wait=0;}
            else if(stage==23&&++wait>15){request("purchased");stage=24;}
            else if(stage==24&&response()!=null){passed.add("All six trade slots copied through GUI; components/tooltips/combined payment and real Trade button purchase");request("pageShop");stage=240;}
            else if(stage==240&&response()!=null&&++wait>10){interaction();stage=241;}
            else if(stage==241&&mc.screen instanceof noppes.npcs.client.gui.custom.GuiCustom gui&&++wait>10){check(gui.guiWrapper.getComponent(901)!=null,"Large trade list has no Next button");gui.mouseClicked(gui.getTotalGuiLeft()+248,gui.getTotalGuiTop()+280,0);gui.mouseReleased(gui.getTotalGuiLeft()+248,gui.getTotalGuiTop()+280,0);stage=242;tradeTestPage=1;wait=0;}
            else if(stage==242&&mc.screen instanceof noppes.npcs.client.gui.custom.GuiCustom gui&&++wait>10){check(gui.guiWrapper.getComponent(900)!=null,"Next page has no Previous button");check(gui.guiWrapper.getComponent(1000+tradeTestPage*10)!=null&&gui.guiWrapper.getComponent(100)!=null,"Paged trade button/item missing or conflicting at "+tradeTestPage);if(tradeTestPage<18){gui.mouseClicked(gui.getTotalGuiLeft()+248,gui.getTotalGuiTop()+280,0);gui.mouseReleased(gui.getTotalGuiLeft()+248,gui.getTotalGuiTop()+280,0);tradeTestPage++;wait=0;}else{gui.mouseClicked(gui.getTotalGuiLeft()+32,gui.getTotalGuiTop()+280,0);gui.mouseReleased(gui.getTotalGuiLeft()+32,gui.getTotalGuiTop()+280,0);tradeTestPage--;stage=243;wait=0;}}
            else if(stage==243&&mc.screen instanceof noppes.npcs.client.gui.custom.GuiCustom gui&&++wait>10){check(gui.guiWrapper.getComponent(1000+tradeTestPage*10)!=null&&gui.guiWrapper.getComponent(100)!=null,"Previous page did not restore its recipe/item");if(tradeTestPage>0){gui.mouseClicked(gui.getTotalGuiLeft()+32,gui.getTotalGuiTop()+280,0);gui.mouseReleased(gui.getTotalGuiLeft()+32,gui.getTotalGuiTop()+280,0);tradeTestPage--;wait=0;}else{check(gui.guiWrapper.getComponent(900)==null,"First page still has Previous button");passed.add("190-row shop reached trade 181 and returned via real Next/Previous packets without component ID collisions");request("idle");stage=25;}}
            else if(stage==25){var r=response();if(r!=null){entityId=r.get("entityId").getAsInt();npcId=UUID.fromString(r.get("uuid").getAsString());if(mc.level.getEntity(entityId)==null||++wait<15)return;wand();stage=26;}}
            else if(stage==26&&mc.screen instanceof noppes.npcs.client.gui.util.GuiNPCInterface&&++wait>10){openEditor();stage=27;}
            else if(stage==27&&mc.screen instanceof FlashNpcEditorScreen){button("Create dialogue");text(116).setValue("A new wand-authored dialogue");button("Save changes");stage=28;}
            else if(stage==28&&mc.screen instanceof FlashNpcEditorScreen editor&&(long)field(editor,"revision")==1){request("idleSaved");stage=29;}
            else if(stage==29&&response()!=null&&++wait>10){button("Back to wand");mc.screen.onClose();interaction();stage=30;}
            else if(stage==30&&mc.screen instanceof noppes.npcs.client.gui.player.GuiDialogInteract&&++wait>10){check(presentation().getAsJsonArray("lines").get(0).getAsJsonObject().get("text").getAsString().equals("A new wand-authored dialogue"),"Newly allocated native dialog failed to open");passed.add("Created working dialogue for an NPC with no graph; missing original reference kept");Files.writeString(out.resolve("client-verification.json"),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("passed",true,"dedicatedClient",true,"blockMigratorLoaded",false,"guiScales",List.of(2,3),"checks",passed)));request("finish");stage=31;}
        }catch(Throwable error){done=true;error.printStackTrace();Files.writeString(out.resolve("client-failure.txt"),"stage="+stage+" "+error);mc.stop();}
    }
}
