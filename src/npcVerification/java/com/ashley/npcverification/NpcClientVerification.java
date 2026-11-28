package com.ashley.npcverification;

import com.ashley.crimeadditions.compat.FlashNpcCompatibility;
import com.google.gson.*;
import com.mojang.blaze3d.platform.NativeImage;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.*;
import net.minecraft.client.gui.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import noppes.npcs.entity.EntityNPCInterface;
import noppes.npcs.shared.client.util.ImageDownloadAlt;

/** Test-only native client rendering, GPU texture and real packet interaction checks. */
@EventBusSubscriber(modid="npcverification",value=Dist.CLIENT)
public final class NpcClientVerification {
    static Path root=Path.of(System.getProperty("npc.root")),report=root.resolve("reports/flashnpcs-20261007");
    static Minecraft mc;static boolean opening,prepared,finished;static int ticks,stage,wait;
    static List<EntityNPCInterface> models=new ArrayList<>();static Map<String,String> skins=new HashMap<>();
    static UUID interactionNpc;static volatile boolean serverReady,purchasePassed;static volatile Throwable serverFailure;static JsonObject selectedGraph;
    static Map<Integer,Integer> trackedPoses=new java.util.concurrent.ConcurrentHashMap<>();
    static int cachedPixels,defaultSkins;static List<Map<String,Object>> renderEvidence=new ArrayList<>();
    static boolean rejoined;
    static boolean duplicateInteractionsSent;
    static boolean billyVerified;static UUID billyNpc;
    static void check(boolean value,String message){if(!value)throw new IllegalStateException(message);}
    @SubscribeEvent public static void tick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event)throws Exception {
        if(!System.getProperty("npc.phase","").equals("client")||Boolean.getBoolean("npc.tradeTooltipChecks")||finished)return;
        mc=Minecraft.getInstance();
        try {
            if(serverFailure!=null)throw new IllegalStateException("Server client-interaction check failed",serverFailure);
            if(++ticks>12000)throw new IllegalStateException("Native client verification timed out at stage "+stage);
            if(ticks%100==0)Files.writeString(report.resolve("runtime-client-progress.json"),NpcRuntimeVerification.GSON.toJson(Map.of("stage",stage,"ticks",ticks,"screen",mc.screen==null?"none":mc.screen.getClass().getName(),"models",models.size())));
            if(mc.screen instanceof AccessibilityOnboardingScreen){mc.options.onboardingAccessibilityFinished();mc.setScreen(new TitleScreen());return;}
            if(!opening&&mc.screen instanceof TitleScreen) {
                opening=true;mc.options.pauseOnLostFocus=false;mc.options.guiScale().set(2);
                mc.createWorldOpenFlows().openWorld("npc-fixture",()->{throw new IllegalStateException("Isolated client world failed to open");});return;
            }
            if(mc.level==null||mc.player==null)return;
            if(Boolean.getBoolean("npc.serverSkins")&&com.ashley.crimeadditions.compat.FlashNpcClient.serverSkinCount()==0)return;
            if(!prepared){prepare();prepared=true;mc.setScreen(new Preview());return;}
            if(stage==1&&serverReady&&++wait>15) {
                for(var pose:trackedPoses.entrySet()) {
                    var tracked=mc.level.getEntity(pose.getKey());
                    check(tracked instanceof EntityNPCInterface,"Native pose entity was not tracked by the client");
                    check(((EntityNPCInterface)tracked).currentAnimation==pose.getValue(),"Native animation packet changed pose "+pose.getValue());
                    float height=pose.getValue()==4?1.5f:pose.getValue()==1?1.3f:1.8f;
                    check(Math.abs(tracked.getBbHeight()-height)<0.0001,"Native client hitbox did not match source pose "+pose.getValue());
                }
                var npc=(EntityNPCInterface)clientEntity(interactionNpc);
                var result=mc.gameMode.interactAt(mc.player,npc,new net.minecraft.world.phys.EntityHitResult(npc,npc.position().add(0,1,0)),net.minecraft.world.InteractionHand.MAIN_HAND);
                check(result.consumesAction(),"Precise right-click fell through to the native trader on the client");
                stage=2;wait=0;
            } else if(stage==2&&mc.screen instanceof noppes.npcs.client.gui.player.GuiDialogInteract dialog&&++wait>10) {
                if(!duplicateInteractionsSent) {
                    duplicateInteractionsSent=true;wait=-20;
                    var npc=(EntityNPCInterface)clientEntity(interactionNpc);
                    for(int i=0;i<3;i++) {
                        check(mc.gameMode.interact(mc.player,npc,net.minecraft.world.InteractionHand.MAIN_HAND).consumesAction(),"Generic interaction was not consumed");
                        mc.gameMode.interactAt(mc.player,npc,new net.minecraft.world.phys.EntityHitResult(npc,npc.position().add(0,1,0)),net.minecraft.world.InteractionHand.MAIN_HAND);
                    }
                    return;
                }
                var field=dialog.getClass().getDeclaredField("lines");field.setAccessible(true);
                var lines=(List<?>)field.get(dialog);check(lines.size()==1,"Initial dialogue history not received: "+lines.size());
                var first=(noppes.npcs.client.TextBlockClient)lines.get(0);check(first.color==0x7a31d2,"NPC dialogue RGB changed: "+Integer.toHexString(first.color));
                screenshot("client-dialogue-initial.png");
                var selected=dialog.getClass().getDeclaredField("selected");selected.setAccessible(true);selected.setInt(dialog,0);
                dialog.keyPressed(257,0,0);stage=3;wait=0;
            } else if(stage==3&&mc.screen instanceof noppes.npcs.client.gui.player.GuiDialogInteract dialog&&++wait>15) {
                var field=dialog.getClass().getDeclaredField("lines");field.setAccessible(true);var lines=(List<?>)field.get(dialog);
                check(lines.size()==3,"Option packet lost dialogue history: "+lines.size());
                check(((noppes.npcs.client.TextBlockClient)lines.get(1)).color==0xffffff&&((noppes.npcs.client.TextBlockClient)lines.get(2)).color==0x7a31d2,"Source dialogue line parity colors changed");
                screenshot("client-dialogue-option.png");dialog.keyPressed(256,0,0);
                stage=31;wait=0;
            } else if(stage==31&&++wait>20) {
                mc.getSingleplayerServer().execute(()-> {
                    var player=mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());
                    check(noppes.npcs.controllers.data.PlayerData.get(player).dialogId==-1,"Escape did not clear the native dialogue ID before opening a trade");
                    prepareTrade();
                });stage=4;wait=0;
            } else if(stage==4&&mc.screen instanceof noppes.npcs.client.gui.custom.GuiCustom gui&&++wait>15) {
                check(gui.guiWrapper.getID()==174281901,"Wrong trade GUI");screenshot("client-three-input-output-trade.png");
                gui.mouseClicked(gui.getTotalGuiLeft()+240,gui.getTotalGuiTop()+32,0);gui.mouseReleased(gui.getTotalGuiLeft()+240,gui.getTotalGuiTop()+32,0);
                stage=5;wait=0;
            } else if(stage==5&&++wait>20) {
                mc.getSingleplayerServer().execute(()->{try{verifyTrade();}catch(Throwable failure){serverFailure=failure;}});stage=6;
            } else if(stage==6&&purchasePassed) {
                if(!billyVerified) {mc.setScreen(null);prepareBilly();stage=50;wait=0;return;}
                check(!net.neoforged.fml.ModList.get().isLoaded("blockmigrator"),"Client independence check loaded BlockMigrator");
                if(Boolean.getBoolean("npc.serverSkins")) {
                    check(com.ashley.crimeadditions.compat.FlashNpcClient.serverSkinCount()==120,"Server archive was not received over the real login payload");
                    check(!Files.exists(mc.gameDirectory.toPath().resolve("flashnpc-skins")),"Server delivery test still has a client skin folder");
                    if(!rejoined) {
                        Files.writeString(report.resolve("runtime-server-skins-first-connection.json"),NpcRuntimeVerification.GSON.toJson(Map.of("passed",true,"receivedUrlSkins",120,"gpuPixelMatches",cachedPixels+defaultSkins)));
                        mc.getSingleplayerServer().halt(false);mc.disconnect();
                        check(com.ashley.crimeadditions.compat.FlashNpcClient.serverSkinCount()==0,"Server skin mappings survived disconnect");
                        rejoined=true;opening=false;prepared=false;stage=0;wait=0;serverReady=false;purchasePassed=false;duplicateInteractionsSent=false;billyVerified=false;
                        models.clear();skins.clear();trackedPoses.clear();renderEvidence.clear();cachedPixels=0;defaultSkins=0;
                        mc.setScreen(new TitleScreen());return;
                    }
                    Files.writeString(report.resolve("runtime-server-skins-client.json"),NpcRuntimeVerification.GSON.toJson(Map.of("passed",true,"receivedUrlSkins",120,"renderedNpcs",models.size(),"gpuPixelMatches",cachedPixels+defaultSkins,"clientSkinFolderExists",false,"blockmigratorLoaded",false,"realLoginPayload",true,"connectionsVerified",2,"clearedOnDisconnect",true)));
                }
                Files.writeString(report.resolve("runtime-right-click-client.json"),NpcRuntimeVerification.GSON.toJson(Map.of("passed",true,"preciseRightClick",true,"duplicateGenericPackets",3,"duplicatePrecisePackets",3,"dialogueHistoryPreserved",true,"nativeTraderDidNotReplaceDialogue",true,"billyBanjoHunt0And2",true,"billyCloseStaysClosed",true,"blockmigratorLoaded",false)));
                Files.writeString(report.resolve("runtime-client.json"),NpcRuntimeVerification.GSON.toJson(Map.of("passed",true,"renderedNpcs",models.size(),"cachedGpuTextures",cachedPixels,"sourceFallbackSkins",defaultSkins,"blockmigratorLoaded",false,"realPacketDialogueAndTrade",true,"realSilentTeleportCommand",true,"realPosePacketHitboxes",true,"models",renderEvidence)));
                finished=true;mc.getSingleplayerServer().halt(false);mc.disconnect();mc.stop();
            } else if(stage==50&&billyNpc!=null&&clientEntity(billyNpc)!=null&&++wait>15) {
                clickBilly();stage=51;wait=0;
            } else if(stage==51&&++wait>20) {
                check(billyDialog()==10030,"Billy's first conversation was replaced by a trader or wrong dialogue");
                mc.gameMode.interact(mc.player,clientEntity(billyNpc),net.minecraft.world.InteractionHand.MAIN_HAND);stage=52;wait=0;
            } else if(stage==52&&++wait>20) {
                check(billyDialog()==10030,"Generic packet replaced Billy's active conversation");
                mc.screen.keyPressed(256,0,0);stage=53;wait=0;
            } else if(stage==53&&++wait>25) {
                check(!(mc.screen instanceof noppes.npcs.client.gui.player.GuiDialogInteract)&&!(mc.screen instanceof noppes.npcs.client.gui.custom.GuiCustom),"Billy's screen reopened after closing");
                mc.getSingleplayerServer().execute(()-> {
                    var player=mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());
                    player.getScoreboard().getOrCreatePlayerScore(player,player.getScoreboard().getObjective("BanjoHunt")).set(2);
                });stage=54;wait=0;
            } else if(stage==54&&++wait>15) {clickBilly();stage=55;wait=0;
            } else if(stage==55&&++wait>20) {
                check(billyDialog()==10045,"Billy's song conversation did not reopen after closing and advancing BanjoHunt; actual dialog="+billyDialog());
                mc.screen.keyPressed(256,0,0);stage=56;wait=0;
            } else if(stage==56&&++wait>25) {
                check(!(mc.screen instanceof noppes.npcs.client.gui.player.GuiDialogInteract)&&!(mc.screen instanceof noppes.npcs.client.gui.custom.GuiCustom),"Billy's song dialogue reopened after closing");
                mc.getSingleplayerServer().execute(()->mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID()).serverLevel().getEntity(billyNpc).discard());
                billyVerified=true;stage=6;
            }
        } catch(Throwable failure) {
            finished=true;Files.writeString(report.resolve("runtime-client-failure.txt"),failure.toString());throw failure;
        }
    }
    static void prepare()throws Exception {
        for(var entry:JsonParser.parseString(Files.readString(root.resolve("outputs/flashnpc-migration-20261007/client/flashnpc-skins/manifest.json"))).getAsJsonArray()) {
            var row=entry.getAsJsonObject();skins.put(row.get("url").getAsString(),row.get("sha256").getAsString());
        }
        for(var entry:JsonParser.parseString(Files.readString(report.resolve("native-export/manifest.json"))).getAsJsonArray()) {
            var row=entry.getAsJsonObject();CompoundTag tag=fixture(row.get("uuid").getAsString());
            var npc=(EntityNPCInterface)EntityType.loadEntityRecursive(tag,mc.level,e->e);npc.refreshDimensions();npc.setCurrentAnimation(npc.ais.getAnimation());models.add(npc);
        }
        var graphs=JsonParser.parseString(Files.readString(report.resolve("native-export/graphs.json"))).getAsJsonObject();
        for(var entry:graphs.entrySet()) {
            var graph=entry.getValue().getAsJsonObject();var node=graph.getAsJsonObject("nodes").getAsJsonObject(graph.get("init").getAsString());
            if(!node.get("function").getAsString().isEmpty()||node.get("text").getAsString().isEmpty()||node.getAsJsonArray("children").isEmpty())continue;
            var child=graph.getAsJsonObject("nodes").getAsJsonObject(node.getAsJsonArray("children").get(0).getAsString());
            if(child.get("function").getAsString().isEmpty()&&!child.get("response").getAsString().isEmpty()){selectedGraph=graph;break;}
        }
        check(selectedGraph!=null,"No representative nested dialogue");
    }
    static CompoundTag fixture(String uuid)throws IOException {try(var input=new DataInputStream(Files.newInputStream(report.resolve("native-export/npcs/"+uuid+".nbt")))){return NbtIo.read(input);}}
    static void screenshot(String name)throws IOException {try(var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())){image.writeToFile(report.resolve(name));}}
    static void prepareInteraction() {
        var server=mc.getSingleplayerServer();server.execute(()-> {
            try {
                var player=server.getPlayerList().getPlayer(mc.player.getUUID());var tag=fixture(models.get(0).getUUID().toString());tag.putUUID("UUID",UUID.randomUUID());
                var npc=(EntityNPCInterface)EntityType.loadEntityRecursive(tag,player.serverLevel(),e->e);npc.setPos(player.getX()+2,player.getY(),player.getZ());
                var marker=npc.getPersistentData().getCompound(FlashNpcCompatibility.MARKER);marker.putString("graph",selectedGraph.toString());marker.putInt("textColor",0x7a31d2);
                player.serverLevel().addFreshEntity(npc);interactionNpc=npc.getUUID();serverReady=true;
                for(int animation:List.of(0,1,4)) {
                    var model=models.stream().filter(x->x.ais.getAnimation()==animation).findFirst().orElseThrow();
                    var poseTag=fixture(model.getUUID().toString());poseTag.putUUID("UUID",UUID.randomUUID());
                    var poseNpc=(EntityNPCInterface)EntityType.loadEntityRecursive(poseTag,player.serverLevel(),e->e);
                    poseNpc.setPos(player.getX()+3+animation,player.getY(),player.getZ()+1);player.serverLevel().addFreshEntity(poseNpc);
                    trackedPoses.put(poseNpc.getId(),animation);
                }
            }catch(Exception failure){try {Files.writeString(report.resolve("runtime-client-failure.txt"),failure.toString());}catch(IOException ignored){}throw new IllegalStateException(failure);}
        });stage=1;wait=0;
    }
    static void prepareTrade() {
        var player=mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());var npc=(EntityNPCInterface)player.serverLevel().getEntity(interactionNpc);
        player.getInventory().clearContent();CompoundTag recipe=new CompoundTag();
        List<ItemStack> costs=List.of(new ItemStack(Items.EMERALD,5),new ItemStack(Items.GOLD_INGOT,2),new ItemStack(Items.COAL));
        List<ItemStack> sales=List.of(new ItemStack(Items.DIAMOND),new ItemStack(Items.REDSTONE,4),new ItemStack(Items.SUGAR,2));
        for(int i=0;i<3;i++){player.getInventory().items.set(i,costs.get(i));recipe.put("buy"+(char)('A'+i),costs.get(i).save(player.registryAccess()));recipe.put("sell"+(char)('A'+i),sales.get(i).save(player.registryAccess()));}
        ListTag trades=new ListTag();trades.add(recipe);npc.getPersistentData().getCompound(FlashNpcCompatibility.MARKER).put("trades",trades);
        player.getInventory().setChanged();FlashNpcCompatibility.Native.openTrades(player,npc);
    }
    static void prepareBilly() {
        mc.getSingleplayerServer().execute(()-> {
            try {
                var player=mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());player.setInvulnerable(true);
                FlashNpcCompatibility.Native.logout(player.getUUID());
                var tag=fixture("f45aaca8-939c-42a9-9375-044646b2b37b");tag.putUUID("UUID",UUID.randomUUID());
                var npc=(EntityNPCInterface)EntityType.loadEntityRecursive(tag,player.serverLevel(),e->e);npc.setPos(player.getX()+2,player.getY(),player.getZ());npc.setInvulnerable(true);
                var board=player.getScoreboard();var objective=board.getObjective("BanjoHunt");
                if(objective==null)objective=board.addObjective("BanjoHunt",net.minecraft.world.scores.criteria.ObjectiveCriteria.DUMMY,Component.literal("BanjoHunt"),net.minecraft.world.scores.criteria.ObjectiveCriteria.RenderType.INTEGER,false,null);
                board.getOrCreatePlayerScore(player,objective).set(0);player.serverLevel().addFreshEntity(npc);billyNpc=npc.getUUID();
            }catch(Throwable failure){serverFailure=failure;}
        });
    }
    static void clickBilly() {
        var npc=clientEntity(billyNpc);
        check(mc.gameMode.interactAt(mc.player,npc,new net.minecraft.world.phys.EntityHitResult(npc,npc.position().add(0,1,0)),net.minecraft.world.InteractionHand.MAIN_HAND).consumesAction(),"Billy's precise click fell through");
    }
    static int billyDialog()throws Exception {
        if(!(mc.screen instanceof noppes.npcs.client.gui.player.GuiDialogInteract gui))return -1;
        var field=gui.getClass().getDeclaredField("dialog");field.setAccessible(true);
        return ((noppes.npcs.controllers.data.Dialog)field.get(gui)).getId();
    }
    static net.minecraft.world.entity.Entity clientEntity(UUID id) {
        for(var entity:mc.level.entitiesForRendering())if(entity.getUUID().equals(id))return entity;
        return null;
    }
    static void verifyTrade() {
        var player=mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());
        for(Item item:List.of(Items.EMERALD,Items.GOLD_INGOT,Items.COAL))check(player.getInventory().items.stream().noneMatch(s->s.is(item)),"Real GUI purchase did not consume all costs");
        int[] wanted={1,4,2};Item[] items={Items.DIAMOND,Items.REDSTONE,Items.SUGAR};
        for(int i=0;i<3;i++) {
            Item item=items[i];int total=player.getInventory().items.stream().filter(s->s.is(item)).mapToInt(ItemStack::getCount).sum();
            for(var drop:player.serverLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,player.getBoundingBox().inflate(8)))if(drop.getItem().is(item)&&player.getUUID().equals(drop.getTarget()))total+=drop.getItem().getCount();
            check(total==wanted[i],"Real GUI purchase output count changed "+item+": "+total);
        }
        player.serverLevel().getEntity(interactionNpc).discard();
        for(int id:trackedPoses.keySet())player.serverLevel().getEntity(id).discard();
        var old=player.position();
        FlashNpcCompatibility.Native.command(player,"tpLocation",new String[]{Double.toString(old.x+2),Double.toString(old.y),Double.toString(old.z+2)});
        check(Math.abs(player.getX()-(old.x+2))<0.001&&Math.abs(player.getZ()-(old.z+2))<0.001,"Actual source teleport command failed");
        purchasePassed=true;
    }
    static final class Preview extends Screen {
        int frame,page;boolean checked;
        long began=System.nanoTime();
        Preview(){super(Component.literal("Native NPC migration verification"));}
        @Override public boolean isPauseScreen(){return false;}
        @Override public void render(GuiGraphics graphics,int mouseX,int mouseY,float partialTick) {
            try {
                graphics.fill(0,0,width,height,0xff26313d);
                graphics.drawString(font,"Native CustomNPCs: all 126 saved NPCs / page "+(page+1),8,5,0xffffff);
                int cellW=width/3,cellH=(height-25)/4;
                for(int i=page*12;i<Math.min(models.size(),page*12+12);i++) {
                    var npc=models.get(i);int j=i%12,x=j%3*cellW,y=25+j/3*cellH;
                    graphics.drawString(font,font.plainSubstrByWidth((i+1)+" "+npc.display.getName(),cellW-10),x+5,y+2,0xffffff);
                    InventoryScreen.renderEntityInInventoryFollowsAngle(graphics,x+5,y+14,x+cellW-5,y+cellH-2,42,0,0.2f,0,npc);
                }
                graphics.flush();frame++;
                // Request every actual native skin before taking any appearance evidence.
                noppes.npcs.client.renderer.RenderNPCInterface.LastTextureTick=6;
                for(var npc:models)mc.getEntityRenderDispatcher().getRenderer(npc).getTextureLocation(npc);
                if(!checked&&frame>60&&checkTextures()){checked=true;frame=0;}
                if(checked&&frame>4) {
                    screenshot(String.format("client-native-%02d.png",page+1));frame=0;
                    if(++page*12>=models.size()){mc.setScreen(null);prepareInteraction();}
                }
                if(!checked&&System.nanoTime()-began>120_000_000_000L)throw new IllegalStateException("Archived skins failed to upload to native GPU textures");
            }catch(Exception failure){try{Files.writeString(report.resolve("runtime-client-failure.txt"),failure.toString());}catch(IOException ignored){}throw new IllegalStateException(failure);}
        }
        boolean checkTextures()throws Exception {
            for(var npc:models) {
                String hash=skins.get(npc.display.getSkinUrl());if(hash==null)continue;
                var location=mc.getEntityRenderDispatcher().getRenderer(npc).getTextureLocation(npc);
                var texture=mc.getTextureManager().getTexture(location,null);
                if(!(texture instanceof net.minecraft.client.renderer.texture.DynamicTexture))return false;
            }
            for(var npc:models) {
                var location=mc.getEntityRenderDispatcher().getRenderer(npc).getTextureLocation(npc);var texture=mc.getTextureManager().getTexture(location);
                String hash=skins.get(npc.display.getSkinUrl());NativeImage expected;
                if(hash!=null)expected=new ImageDownloadAlt(null,"",location,location,true,null).parseUserSkin(NativeImage.read(Files.readAllBytes(root.resolve("outputs/flashnpc-migration-20261007/client/flashnpc-skins/"+hash+".png"))));
                else expected=NativeImage.read(Files.readAllBytes(root.resolve("outputs/flashnpc-migration-20261007/client/flashnpc-skins/source-steve.png")));
                try(expected;var actual=new NativeImage(64,64,false)) {
                    texture.bind();actual.downloadTexture(0,false);
                    for(int y=0;y<64;y++)for(int x=0;x<64;x++)check(actual.getPixelRGBA(x,y)==expected.getPixelRGBA(x,y),"Native GPU skin differs from source cache "+npc.getUUID()+" at "+x+","+y);
                }
                if(hash!=null)cachedPixels++;else defaultSkins++;
                renderEvidence.add(Map.of("uuid",npc.getUUID().toString(),"name",npc.display.getName(),"type",net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(npc.getType()).toString(),"animation",npc.ais.getAnimation(),"texture",location.toString(),"gpuPixelsMatch",true));
            }
            Files.writeString(report.resolve("runtime-client-skins.json"),NpcRuntimeVerification.GSON.toJson(Map.of("passed",true,"cachedGpuTextures",cachedPixels,"sourceFallbackSkins",defaultSkins,"models",renderEvidence)));
            return true;
        }
    }
}
