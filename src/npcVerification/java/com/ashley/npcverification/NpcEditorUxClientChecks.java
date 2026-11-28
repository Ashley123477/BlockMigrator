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
@EventBusSubscriber(modid="npcverification",value=Dist.CLIENT)
public final class NpcEditorUxClientChecks {
    static final Path out=Path.of(System.getProperty("npc.root")).resolve("outputs/npc-editor-ux-20261010");
    static Minecraft mc;static int ticks,stage,wait,sequence,entityId;static boolean connecting,done;static String pendingShot;static Screen shotScreen;
    static void check(boolean ok,String why){if(!ok)throw new IllegalStateException(why);}
    static Object field(Object o,String name)throws Exception{var f=o.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(o);}
    static void request(String action)throws Exception{var r=new JsonObject();r.addProperty("sequence",++sequence);r.addProperty("action",action);Files.writeString(out.resolve("editor-command.json"),r.toString());wait=0;}
    static JsonObject response()throws Exception{Path p=out.resolve("editor-response.json");if(!Files.exists(p))return null;JsonObject r;try{r=JsonParser.parseString(Files.readString(p)).getAsJsonObject();}catch(Exception e){return null;}if(r.get("sequence").getAsInt()!=sequence)return null;check(r.get("passed").getAsBoolean(),"Server check failed: "+r);return r;}
    static void button(String title){var b=(Button)mc.screen.children().stream().filter(w->w instanceof Button v&&v.getMessage().getString().equals(title)).findFirst().orElseThrow(()->new IllegalStateException("No button: "+title+" / "+mc.screen));click(b);}
    static void prefix(String title){var b=(Button)mc.screen.children().stream().filter(w->w instanceof Button v&&v.getMessage().getString().startsWith(title)).findFirst().orElseThrow(()->new IllegalStateException("No prefix: "+title));click(b);}
    static void click(Button b){var s=mc.screen;double x=b.getX()+10,y=b.getY()+Math.min(10,b.getHeight()/2);if(s instanceof FlashNpcEditorCanvas c){x=c.screenX(x);y=c.screenY(y);}s.mouseClicked(x,y,0);s.mouseReleased(x,y,0);}
    static MultiLineEditBox text(int y){return (MultiLineEditBox)mc.screen.children().stream().filter(w->w instanceof MultiLineEditBox b&&b.getY()==y).findFirst().orElseThrow();}
    static void shot(String name){pendingShot=name;shotScreen=mc.screen;}
    @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.LOWEST) public static void render(net.neoforged.neoforge.client.event.ScreenEvent.Render.Post e)throws Exception{if(pendingShot==null||e.getScreen()!=shotScreen)return;e.getGuiGraphics().flush();net.minecraft.client.Screenshot.takeScreenshot(mc.getMainRenderTarget()).writeToFile(out.resolve(pendingShot));pendingShot=null;shotScreen=null;}
    static void collision(){var gui=(noppes.npcs.client.gui.util.GuiNPCInterface)mc.screen;var b=FlashNpcEditorClient.button(mc.screen);check(b!=null,"No wand entry");check(b.getY()>=gui.guiTop+Math.max(220,gui.imageHeight)||b.getY()+b.getHeight()<=gui.guiTop-17||b.getX()+b.getWidth()<=gui.guiLeft||b.getX()>=gui.guiLeft+gui.imageWidth,"Entry covers native controls");check(b.getY()>=0&&b.getY()+20<=mc.screen.height,"Entry outside screen");}
    static void open(){var b=FlashNpcEditorClient.button(mc.screen);var e=new net.neoforged.neoforge.client.event.ScreenEvent.MouseButtonPressed.Pre(mc.screen,b.getX()+10,b.getY()+10,0);NeoForge.EVENT_BUS.post(e);check(e.isCanceled(),"Entry click missed");}
    @SubscribeEvent public static void tick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event)throws Exception{
        if(!System.getProperty("npc.phase","").equals("editor-ux-client")||done)return;mc=Minecraft.getInstance();
        try{if(++ticks>9000)throw new IllegalStateException("Timed out stage="+stage);if(ticks%50==0)Files.writeString(out.resolve("client-progress.json"),new Gson().toJson(Map.of("stage",stage,"ticks",ticks,"screen",mc.screen==null?"none":mc.screen.getClass().getName())));
            if(mc.screen instanceof AccessibilityOnboardingScreen){mc.options.onboardingAccessibilityFinished();mc.setScreen(new TitleScreen());return;}
            if(!connecting&&mc.screen instanceof TitleScreen&&Files.exists(out.resolve("editor-ready.json"))){connecting=true;mc.options.pauseOnLostFocus=false;mc.options.guiScale().set(2);mc.resizeDisplay();ConnectScreen.startConnecting(new TitleScreen(),mc,net.minecraft.client.multiplayer.resolver.ServerAddress.parseString("127.0.0.1:25595"),new net.minecraft.client.multiplayer.ServerData("NPC UX verification","127.0.0.1:25595",net.minecraft.client.multiplayer.ServerData.Type.OTHER),false,null);return;}
            if(stage==22&&response()!=null){done=true;mc.stop();return;}if(connecting&&mc.screen instanceof DisconnectedScreen)throw new IllegalStateException("Disconnected at "+stage);if(mc.player==null||mc.level==null)return;
            if(stage==0){request("billy");stage=1;}
            else if(stage==1){var r=response();if(r!=null){entityId=r.get("entityId").getAsInt();if(mc.level.getEntity(entityId)==null||++wait<20)return;mc.setScreen(null);mc.gameMode.interact(mc.player,mc.level.getEntity(entityId),InteractionHand.MAIN_HAND);stage=2;wait=0;}}
            else if(stage==2&&mc.screen instanceof noppes.npcs.client.gui.mainmenu.GuiNpcDisplay&&++wait>10){collision();shot("wand-clear-scale2.png");stage=3;wait=0;}
            else if(stage==3&&pendingShot==null&&++wait>8){mc.options.guiScale().set(3);mc.resizeDisplay();stage=4;wait=0;}
            else if(stage==4&&++wait>8){collision();shot("wand-clear-scale3.png");stage=5;}
            else if(stage==5&&pendingShot==null){open();stage=6;}
            else if(stage==6&&mc.screen instanceof FlashNpcEditorScreen){check(mc.screen.children().stream().noneMatch(w->w instanceof MultiLineEditBox),"Automatic root still shows blank dialogue fields");check(mc.screen.children().stream().anyMatch(w->w instanceof Button b&&b.getMessage().getString().equals("If BanjoHunt < 1")),"Score outcomes hidden");var graph=(JsonObject)field(mc.screen,"graph");var root=graph.getAsJsonObject("nodes").getAsJsonObject(graph.get("init").getAsString());var original=root.getAsJsonArray("children").deepCopy();var keys=graph.getAsJsonObject("nodes").keySet().stream().filter(k->!k.equals(graph.get("init").getAsString())).limit(6).toList();keys.forEach(root.getAsJsonArray("children")::add);mc.resizeDisplay();check(mc.screen.children().stream().filter(w->w instanceof Button b&&b.getX()==250&&b.getY()>=262).allMatch(w->((Button)w).getY()+((Button)w).getHeight()<=432),"Eight branch destinations cover the footer");root.add("children",original);mc.options.guiScale().set(2);mc.resizeDisplay();shot("billy-start-check.png");stage=7;}
            else if(stage==7&&pendingShot==null){button("If BanjoHunt < 1");check(text(123).getValue().contains("misplaced my banjo"),"Fail destination wrong");shot("billy-banjo-request.png");stage=8;}
            else if(stage==8&&pendingShot==null){prefix("You: Sure!");check(text(123).getValue().equals("Sure!"),"Reply click retargeted instead of navigated");check(text(207).getValue().contains("move around"),"NPC response not shown");shot("billy-reply-answer.png");stage=9;}
            else if(stage==9&&pendingShot==null){button("Back");check(text(123).getValue().contains("misplaced my banjo"),"Back lost previous step");button("Start");button("If BanjoHunt >= 1");button("If BanjoHunt >= 2");check(text(123).getValue().contains("song"),"Nested score branch hidden/wrong");button("Preview");stage=10;}
            else if(stage==10&&mc.screen.getClass().getName().endsWith("$PreviewForm")){button("If BanjoHunt < 1");button("Sure!");check(((List<?>)field(mc.screen,"transcript")).toString().contains("move around"),"Preview missing reply response");shot("billy-conversation-preview.png");stage=11;}
            else if(stage==11&&pendingShot==null){button("Restart preview");button("If BanjoHunt >= 1");button("If BanjoHunt >= 2");button("\"Dooley\"");check(((List<?>)field(mc.screen,"transcript")).toString().contains("Would set block"),"Preview omitted action explanation");button("Back to editor");request("previewed");stage=12;}
            else if(stage==12&&response()!=null){button("Start");button("If BanjoHunt < 1");prefix("You: Sure!");text(207).setValue("UX verification: Thanks for helping find my banjo.");button("Save changes");stage=13;}
            else if(stage==13&&mc.screen instanceof FlashNpcEditorScreen&&(long)field(mc.screen,"revision")==1){request("saved");stage=14;}
            else if(stage==14&&response()!=null){button("Back to wand");mc.options.guiScale().set(4);mc.resizeDisplay();stage=15;wait=0;}
            else if(stage==15&&++wait>10){check(FlashNpcEditorClient.button(mc.screen)==null,"Small screen entry covers native panel");
                // Call the same key hook with held Ctrl simulated through the GLFW key state is not possible without OS input.
                // Verify the documented fallback opens the identical authenticated request directly.
                FlashNpcEditorClient.open(mc.screen);stage=16;}
            else if(stage==16&&mc.screen instanceof FlashNpcEditorScreen){shot("billy-editor-scale4.png");stage=17;}
            else if(stage==17&&pendingShot==null){Files.writeString(out.resolve("client-verification.json"),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("passed",true,"guiScales",List.of(2,3,4),"nativeEntryNoOverlap",true,"nestedBranchesAndReplyNavigation",true,"backAndStart",true,"readOnlyConversationPreview",true,"realGuiEditSaved",true,"smallScreenAuthenticatedFallback",true)));request("finish");stage=22;}
        }catch(Throwable e){done=true;e.printStackTrace();Files.writeString(out.resolve("client-failure.txt"),"stage="+stage+" "+e);mc.stop();}
    }
}
