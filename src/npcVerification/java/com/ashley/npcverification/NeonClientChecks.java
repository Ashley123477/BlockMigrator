package com.ashley.npcverification;
import com.ashley.crimeadditions.compat.*;
import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.*;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.util.RandomSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
@EventBusSubscriber(modid="npcverification",value=Dist.CLIENT)
public final class NeonClientChecks {
    static boolean done;
    @SubscribeEvent public static void tick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event)throws Exception {
        if(done||!System.getProperty("npc.phase","").equals("neon-client"))return;var mc=Minecraft.getInstance();
        if(mc.screen instanceof net.minecraft.client.gui.screens.AccessibilityOnboardingScreen){mc.options.onboardingAccessibilityFinished();mc.setScreen(new TitleScreen());return;}
        if(!(mc.screen instanceof TitleScreen))return;done=true;var root=Path.of(System.getProperty("npc.root"));var out=root.resolve("outputs/neon-letters-20261009");
        try {
            int models=0,originalPixels=0;
            for(var entry:NeonLetters.GLYPHS.entrySet())for(DyeColor colour:DyeColor.values())for(Direction facing:Direction.values())for(boolean water:List.of(false,true)) {
                var state=entry.getValue().get().defaultBlockState().setValue(NeonLetters.Letter.COLOUR,colour).setValue(BlockStateProperties.FACING,facing).setValue(BlockStateProperties.WATERLOGGED,water);var model=mc.getBlockRenderer().getBlockModel(state);var quads=new ArrayList<net.minecraft.client.renderer.block.model.BakedQuad>();quads.addAll(model.getQuads(state,null,RandomSource.create(0)));for(Direction side:Direction.values())quads.addAll(model.getQuads(state,side,RandomSource.create(0)));
                NeonRuntimeChecks.check(quads.size()==2,"Letter model missing or not original flat plane");for(var quad:quads){NeonRuntimeChecks.check(quad.isTinted()&&quad.getTintIndex()==0,"Letter tint unavailable");NeonRuntimeChecks.check(!quad.getSprite().contents().name().getPath().equals("missingno"),"Missing neon texture");}
                int actual=mc.getBlockColors().getColor(state,null,null,0);NeonRuntimeChecks.check(actual==NeonLetterClient.tint(colour),"Registered letter colour handler missing");var stack=NeonLetters.stack(state);var itemModel=mc.getItemRenderer().getModel(stack,null,null,0);var itemQuads=itemModel.getQuads(null,null,RandomSource.create(0));NeonRuntimeChecks.check(!itemQuads.isEmpty(),"Coloured item model missing");String expected=entry.getKey()+"_"+(NeonLetters.SOURCE_COLOURS.contains(colour)?colour.getName():"white");NeonRuntimeChecks.check(itemQuads.getFirst().getSprite().contents().name().getPath().endsWith(expected),"Item model lost its saved original colour");models++;
            }
            // Confirm original PNG pixels from packaged resources rather than approximating old colours.
            var assets=JsonParser.parseString(Files.readString(out.resolve("asset-preservation.json"))).getAsJsonObject().getAsJsonObject("assets");
            for(var entry:assets.entrySet()){var location=net.minecraft.resources.ResourceLocation.parse("crimeadditions:"+entry.getKey().substring("assets/crimeadditions/".length()));try(var resource=mc.getResourceManager().open(location);var source=Files.newInputStream(root.resolve("crime-npc-compat/src/main/resources").resolve(entry.getKey()));var expected=com.mojang.blaze3d.platform.NativeImage.read(source);var actual=com.mojang.blaze3d.platform.NativeImage.read(resource)){NeonRuntimeChecks.check(expected.getWidth()==actual.getWidth()&&expected.getHeight()==actual.getHeight(),"Original texture dimensions changed");for(int y=0;y<expected.getHeight();y++)for(int x=0;x<expected.getWidth();x++){NeonRuntimeChecks.check(actual.getPixelRGBA(x,y)==expected.getPixelRGBA(x,y),"Original texture pixel changed");originalPixels++;}}}
            Files.writeString(out.resolve("client-verification.json"),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("passed",true,"bakedStates",models,"originalTextures",assets.size(),"originalPixels",originalPixels,"allDyeTintsRegistered",true,"colouredItemModels",true,"noMissingTextures",true,"scope","Native client baked block/item models, tint handlers and loaded original texture pixels")));
            mc.options.guiScale().set(2);mc.resizeDisplay();mc.setScreen(new Preview());
        }catch(Throwable e){Files.writeString(out.resolve("client-failure.txt"),e.toString());mc.stop();throw e;}
    }
    static final class Preview extends net.minecraft.client.gui.screens.Screen {
        int frames;
        Preview(){super(net.minecraft.network.chat.Component.literal("Neon lettering preview"));}
        @Override public void render(net.minecraft.client.gui.GuiGraphics graphics,int x,int y,float partial) {
            graphics.fill(0,0,width,height,0xff30343b);graphics.drawString(font,"Original lettering / all 16 dye colours",8,8,0xffffff);
            for(int column=0;column<26;column++)graphics.drawString(font,String.valueOf((char)('A'+column)),74+column*20,24,0xffffff);
            var colours=new ArrayList<DyeColor>(List.of(DyeColor.WHITE,DyeColor.RED,DyeColor.BLUE,DyeColor.GREEN,DyeColor.YELLOW,DyeColor.ORANGE,DyeColor.PINK,DyeColor.PURPLE));for(DyeColor colour:DyeColor.values())if(!colours.contains(colour))colours.add(colour);
            for(int row=0;row<16;row++){var colour=colours.get(row);graphics.drawString(font,colour.getName(),4,42+row*22,0xffffff);for(int column=0;column<26;column++){var state=NeonLetters.GLYPHS.get("letter_"+(char)('a'+column)).get().defaultBlockState().setValue(NeonLetters.Letter.COLOUR,colour);graphics.renderItem(NeonLetters.stack(state),70+column*20,36+row*22);}}
            graphics.drawString(font,"Numbers and arrows (white)",8,404,0xffffff);int column=0;for(var entry:NeonLetters.GLYPHS.entrySet())if(!entry.getKey().startsWith("letter_"))graphics.renderItem(NeonLetters.stack(entry.getValue().get().defaultBlockState()),200+column++*20,398);
        }
    }
    @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.LOWEST) public static void preview(net.neoforged.neoforge.client.event.ScreenEvent.Render.Post event)throws Exception {
        if(!(event.getScreen() instanceof Preview preview)||++preview.frames!=12)return;event.getGuiGraphics().flush();var mc=Minecraft.getInstance();
        try(var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())){image.writeToFile(Path.of(System.getProperty("npc.root")).resolve("outputs/neon-letters-20261009/lettering-preview.png"));}mc.stop();
    }
}
