package com.ashley.npcverification;
import com.ashley.crimeadditions.compat.*;
import com.google.gson.*;
import com.mojang.blaze3d.platform.NativeImage;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
@EventBusSubscriber(modid="npcverification",value=Dist.CLIENT)
public final class NpcEditorTextRenderChecks {
    static final Path out=Path.of(System.getProperty("npc.root")).resolve("outputs/npc-editor-text-20261010");
    static Minecraft mc;static int stage,ticks,wait,caseIndex;static boolean started,done;static String shot;static FlashNpcEditorScreen editor;
    static final int[][] cases={{1280,960,2},{1280,960,3},{1280,960,4},{1280,960,5},{2382,1311,3},{2382,1311,4},{2382,1311,5}};
    static final List<Map<String,Object>> evidence=new ArrayList<>();
    static void check(boolean ok,String why){if(!ok)throw new IllegalStateException(why);}
    static Object field(Object o,String name)throws Exception{var f=o.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(o);}
    static MultiLineEditBox text(int y){return (MultiLineEditBox)mc.screen.children().stream().filter(w->w instanceof MultiLineEditBox b&&b.getY()==y).findFirst().orElseThrow();}
    static void button(String prefix){var b=(Button)mc.screen.children().stream().filter(w->w instanceof Button v&&v.getMessage().getString().startsWith(prefix)).findFirst().orElseThrow(()->new IllegalStateException("Missing "+prefix));var c=(FlashNpcEditorCanvas)mc.screen;double x=c.screenX(b.getX()+10),y=c.screenY(b.getY()+10);c.mouseClicked(x,y,0);c.mouseReleased(x,y,0);}
    static void makeEditor()throws Exception{var all=JsonParser.parseString(Files.readString(Path.of(System.getProperty("npc.root")).resolve("reports/flashnpcs-20261007/native-export/graphs.json"))).getAsJsonObject();var marker=new CompoundTag();marker.putString("graph",FlashNpcEditorData.graph(all.get("Billy").toString()).toString());marker.putInt("textColor",0xffffff);editor=new FlashNpcEditorScreen(new TitleScreen(),0,UUID.randomUUID(),"Billy",UUID.randomUUID(),0,FlashNpcEditorData.snapshot(marker));mc.setScreen(editor);check(((String)field(editor,"nodeKey")).equals("1"),"Opening node is not Howdy traveler");check((int)field(editor,"nodePage")==0,"Opening line is not on page 1");check(text(123).getValue().startsWith("Howdy traveler"),"Opening text missing");}
    static int bright(NativeImage image,FlashNpcEditorCanvas c,MultiLineEditBox b){double sx=image.getWidth()/(double)c.width,sy=image.getHeight()/(double)c.height;int x1=(int)Math.ceil(c.screenX(b.getX()+4)*sx),x2=(int)Math.floor(c.screenX(b.getX()+b.getWidth()-4)*sx),y1=(int)Math.ceil(c.screenY(b.getY()+4)*sy),y2=(int)Math.floor(c.screenY(b.getY()+b.getHeight()-4)*sy),count=0;for(int y=Math.max(0,y1);y<Math.min(image.getHeight(),y2);y++)for(int x=Math.max(0,x1);x<Math.min(image.getWidth(),x2);x++){int colour=image.getPixelRGBA(x,y);if((colour&255)>180&&((colour>>8)&255)>180&&((colour>>16)&255)>180)count++;}return count;}
    @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.LOWEST) public static void render(net.neoforged.neoforge.client.event.ScreenEvent.Render.Post e)throws Exception{
        if(shot==null||e.getScreen()!=mc.screen||done)return;
        try{e.getGuiGraphics().flush();try(var image=net.minecraft.client.Screenshot.takeScreenshot(mc.getMainRenderTarget())){var canvas=(FlashNpcEditorCanvas)mc.screen;var boxes=mc.screen.children().stream().filter(w->w instanceof MultiLineEditBox).map(w->(MultiLineEditBox)w).toList();var counts=new ArrayList<Integer>();for(var b:boxes)if(!b.getValue().isEmpty()){int count=bright(image,canvas,b);check(count>40,"Populated box is visually empty at "+shot+" y="+b.getY()+" pixels="+count);counts.add(count);}check(!counts.isEmpty(),"No populated fields");image.writeToFile(out.resolve(shot));evidence.add(Map.of("image",shot,"windowWidth",image.getWidth(),"windowHeight",image.getHeight(),"guiWidth",mc.screen.width,"guiHeight",mc.screen.height,"scale",mc.options.guiScale().get(),"visibleTextPixels",counts));}shot=null;}
        catch(Throwable failure){fail(failure);}
    }
    static void fail(Throwable failure)throws Exception{done=true;failure.printStackTrace();Files.writeString(out.resolve("render-failure.txt"),"case="+caseIndex+" stage="+stage+" "+failure);mc.stop();}
    @SubscribeEvent public static void tick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event)throws Exception{
        if(!System.getProperty("npc.phase","").equals("editor-render-client")||done)return;mc=Minecraft.getInstance();
        try{if(++ticks>6000)throw new IllegalStateException("Render test timed out");if(mc.screen instanceof AccessibilityOnboardingScreen){mc.options.onboardingAccessibilityFinished();mc.setScreen(new TitleScreen());return;}if(!started){if(!(mc.screen instanceof TitleScreen))return;started=true;mc.options.pauseOnLostFocus=false;}
            if(++wait<8||shot!=null)return;wait=0;
            if(stage==0){var config=cases[caseIndex];org.lwjgl.glfw.GLFW.glfwSetWindowSize(mc.getWindow().getWindow(),config[0],config[1]);mc.options.guiScale().set(config[2]);mc.resizeDisplay();stage=1;}
            else if(stage==1){makeEditor();shot="opening-"+caseIndex+".png";stage=2;}
            else if(stage==2){button("You: Sure!");check((int)field(editor,"nodePage")==0,"First reply not kept on page 1");check(text(207).getValue().contains("move around"),"Source response missing");shot="reply-"+caseIndex+".png";stage=3;}
            else if(stage==3){var b=text(207);String before=b.getValue();mc.screen.setFocused(b);b.keyPressed(269,0,0);check(b.charTyped('Ω',0),"Typing failed");check(b.getValue().length()==before.length()+1&&b.getValue().contains("Ω"),"Typed character not retained");var data=(CompoundTag)field(editor,"data");check(JsonParser.parseString(data.getString("graph")).getAsJsonObject().getAsJsonObject("nodes").getAsJsonObject("1/0").get("response").getAsString().equals(b.getValue()),"Typing did not update the editable graph");mc.screen.setFocused(null);shot="typed-"+caseIndex+".png";stage=4;}
            else if(stage==4){var b=text(207);b.setValue(java.util.stream.IntStream.range(0,48).mapToObj(i->"Visible scrolling line "+i).collect(java.util.stream.Collectors.joining("\n")));var set=AbstractScrollWidget.class.getDeclaredMethod("setScrollAmount",double.class);set.setAccessible(true);set.invoke(b,0.0);editor.mouseScrolled(editor.screenX(b.getX()+10),editor.screenY(b.getY()+10),0,-3);var scroll=AbstractScrollWidget.class.getDeclaredMethod("scrollAmount");scroll.setAccessible(true);check((double)scroll.invoke(b)>0,"Scrolling did not move text");shot="scroll-"+caseIndex+".png";stage=5;}
            else if(stage==5){button("Start");check((int)field(editor,"nodePage")==0&&text(123).getValue().startsWith("Howdy traveler"),"Start did not align list and displayed opening");button("All nodes");button("Start");check(((String)field(editor,"nodeKey")).equals("0"),"Automatic start check is not editable in All nodes");button("Conversation");check(text(123).getValue().startsWith("Howdy traveler"),"Conversation mode did not return to opening");var type=Class.forName("com.ashley.crimeadditions.compat.FlashNpcEditorScreen$ItemDataForm");var constructor=type.getDeclaredConstructor(FlashNpcEditorScreen.class);constructor.setAccessible(true);mc.setScreen((Screen)constructor.newInstance(editor));text(70).setValue("{id:\"minecraft:paper\",count:1}");shot="item-data-"+caseIndex+".png";stage=6;}
            else if(stage==6){if(++caseIndex<cases.length){mc.setScreen(new TitleScreen());stage=0;}else{Files.writeString(out.resolve("render-verification.json"),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("passed",true,"openingOnPageOne",true,"replyAndStartAligned",true,"automaticChecksStillEditable",true,"typingUpdatesDraft",true,"scrollingVisible",true,"screenshots",evidence)));done=true;mc.stop();}}
        }catch(Throwable failure){fail(failure);}
    }
}
