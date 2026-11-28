package com.ashley.npcverification;

import com.google.gson.GsonBuilder;
import java.nio.file.*;
import java.util.*;
import com.ashley.crimeadditions.compat.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

@EventBusSubscriber(modid="npcverification",value=Dist.CLIENT)
public final class GeometryClientChecks {
    static boolean done;
    @SubscribeEvent public static void tick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event)throws Exception {
        if(done||!System.getProperty("npc.phase","").equals("geometry-client"))return;
        var mc=Minecraft.getInstance();
        if(mc.screen instanceof net.minecraft.client.gui.screens.AccessibilityOnboardingScreen){mc.options.onboardingAccessibilityFinished();mc.setScreen(new TitleScreen());return;}
        if(!(mc.screen instanceof TitleScreen))return;
        done=true;Path root=Path.of(System.getProperty("npc.root")),out=root.resolve("outputs/geometry-hank-20261009");
        try {
            int models=0;
            for(var block:LegacyCatwalks.MATERIALS.values())for(var state:block.get().getStateDefinition().getPossibleStates()) {
                var model=mc.getBlockRenderer().getBlockModel(state);var quads=new ArrayList<net.minecraft.client.renderer.block.model.BakedQuad>();
                quads.addAll(model.getQuads(state,null,RandomSource.create(0)));for(Direction d:Direction.values())quads.addAll(model.getQuads(state,d,RandomSource.create(0)));
                GeometryRuntimeChecks.check(!quads.isEmpty(),"Missing catwalk model");float min=Float.POSITIVE_INFINITY,max=Float.NEGATIVE_INFINITY;
                for(var q:quads){GeometryRuntimeChecks.check(!q.getSprite().contents().name().getPath().equals("missingno"),"Missing Create Deco catwalk texture");var v=q.getVertices();int stride=v.length/4;for(int i=0;i<4;i++){float y=Float.intBitsToFloat(v[i*stride+1]);min=Math.min(min,y);max=Math.max(max,y);}}
                boolean bottom=state.getValue(LegacyCatwalks.Catwalk.BOTTOM);float base=bottom?0:-0.125f;
                boolean rails=state.getValue(LegacyCatwalks.Catwalk.NORTH)||state.getValue(LegacyCatwalks.Catwalk.EAST)||state.getValue(LegacyCatwalks.Catwalk.SOUTH)||state.getValue(LegacyCatwalks.Catwalk.WEST);
                GeometryRuntimeChecks.check(Math.abs(min-base)<0.0001f&&Math.abs(max-(rails?base+1:base+0.125f))<0.0001f,"Rendered catwalk height differs from collision/source");models++;
            }
            var assets=FlashNpcSkinData.readFolder(root.resolve("outputs/flashnpc-migration-20261007/client/flashnpc-skins"));
            var hank=assets.stream().filter(a->a.url().equals(FlashNpcCompatibility.Native.HANK_SKIN)).findFirst().orElseThrow();
            FlashNpcClient.installServerSkins(FlashNpcSkinData.encode(assets));GeometryRuntimeChecks.check(FlashNpcClient.serverSkinCount()==120,"Skin archive incomplete");
            var location=ResourceLocation.fromNamespaceAndPath("crimeadditions","flashnpc_skin/"+hank.hash());var texture=mc.getTextureManager().getTexture(location,null);
            GeometryRuntimeChecks.check(texture instanceof net.minecraft.client.renderer.texture.DynamicTexture,"Hank texture not uploaded");
            var parser=new noppes.npcs.shared.client.util.ImageDownloadAlt(null,"",location,location,true,null);
            try(var expected=parser.parseUserSkin(com.mojang.blaze3d.platform.NativeImage.read(hank.png()));var actual=new com.mojang.blaze3d.platform.NativeImage(64,64,false)){
                texture.bind();actual.downloadTexture(0,false);for(int y=0;y<64;y++)for(int x=0;x<64;x++)GeometryRuntimeChecks.check(actual.getPixelRGBA(x,y)==expected.getPixelRGBA(x,y),"Hank GPU pixels differ from archive");
            }
            Files.writeString(out.resolve("client-verification.json"),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("passed",true,"catwalkModels",models,"noMissingTextures",true,"renderedHeightMatchesCollisionAndSource",true,"hankGpuPixels",4096,"hankSkinSHA256",hank.hash(),"allArchivedSkinsUploaded",120,"scope","Native client model baking and GPU texture check; server recovery/persistence tested separately")));
        }catch(Throwable failure){Files.writeString(out.resolve("client-failure.txt"),failure.toString());throw failure;}
        finally{mc.stop();}
    }
}
