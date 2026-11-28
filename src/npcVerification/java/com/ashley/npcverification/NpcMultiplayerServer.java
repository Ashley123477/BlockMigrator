package com.ashley.npcverification;

import com.ashley.crimeadditions.compat.FlashNpcCompatibility;
import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.*;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import noppes.npcs.entity.EntityNPCInterface;

/** Test-only interprocess coordination; client clicks and purchases still use real packets. */
@EventBusSubscriber(modid="npcverification")
public final class NpcMultiplayerServer {
    static final Path root=Path.of(System.getProperty("npc.root")),report=root.resolve("reports/flashnpcs-20261007");
    static MinecraftServer server;static int sequence;static EntityNPCInterface npc;static CompoundTag recipe;static List<Map<String,Object>> checks=new ArrayList<>();
    static boolean enabled(){return System.getProperty("npc.phase","").equals("multiplayer");}
    static void check(boolean ok,String message){if(!ok)throw new IllegalStateException(message);}
    @SubscribeEvent public static void started(net.neoforged.neoforge.event.server.ServerStartedEvent event)throws Exception {
        if(!enabled())return;
        server=event.getServer();
        check(server instanceof net.minecraft.server.dedicated.DedicatedServer,"Multiplayer test started an integrated server");
        check(!net.neoforged.fml.ModList.get().isLoaded("blockmigrator"),"Multiplayer loaded BlockMigrator");
        Files.writeString(report.resolve("multiplayer-ready.json"),"{\"ready\":true}");
    }
    @SubscribeEvent public static void tick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event)throws Exception {
        if(!enabled()||server==null||server.getPlayerList().getPlayers().isEmpty())return;
        var command=report.resolve("multiplayer-command.json");if(!Files.exists(command))return;
        JsonObject request;
        try{request=JsonParser.parseString(Files.readString(command)).getAsJsonObject();}catch(Exception incomplete){return;}
        int next=request.get("sequence").getAsInt();if(next<=sequence)return;sequence=next;
        var response=new JsonObject();response.addProperty("sequence",sequence);
        try {
            var player=server.getPlayerList().getPlayers().getFirst();
            switch(request.get("action").getAsString()) {
                case "spawn" -> {
                    if(npc!=null)npc.discard();
                    player.closeContainer();FlashNpcCompatibility.Native.logout(player.getUUID());
                    player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);player.setInvulnerable(true);
                    player.getAbilities().mayfly=true;player.getAbilities().flying=true;player.onUpdateAbilities();
                    player.teleportTo(player.serverLevel(),0.5,121,0.5,Set.of(),0,0);
                    for(int x=-2;x<5;x++)for(int z=-2;z<3;z++)player.serverLevel().setBlock(new net.minecraft.core.BlockPos(x,120,z),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),3);
                    CompoundTag tag;
                    try(var in=new DataInputStream(Files.newInputStream(report.resolve("native-export/npcs/"+request.get("uuid").getAsString()+".nbt")))){tag=NbtIo.read(in);}
                    tag.putUUID("UUID",UUID.randomUUID());
                    npc=(EntityNPCInterface)EntityType.loadEntityRecursive(tag,player.serverLevel(),e->e);
                    npc.setPos(2.5,121,0.5);npc.setInvulnerable(true);
                    var marker=npc.getPersistentData().getCompound(FlashNpcCompatibility.MARKER);
                    var origin=new CompoundTag();origin.putInt("X",2);origin.putInt("Y",121);origin.putInt("Z",0);marker.put("activeOrigin",origin);
                    player.serverLevel().addFreshEntity(npc);
                    response.addProperty("entityId",npc.getId());response.addProperty("name",npc.display.getName());
                    String graph=marker.getString("graph");String function="openTrades";int dialog=-1;
                    if(!graph.isEmpty()) {
                        var data=JsonParser.parseString(graph).getAsJsonObject();var key=FlashNpcCompatibility.Native.evaluate(player,data,data.get("init").getAsString(),0);
                        var node=data.getAsJsonObject("nodes").getAsJsonObject(key);function=node.get("function").getAsString();dialog=node.get("dialogId").getAsInt();
                    }
                    boolean hasTrades=marker.getList("trades",10).stream().map(t->(CompoundTag)t).anyMatch(t->
                        (t.contains("buyA")||t.contains("buyB")||t.contains("buyC"))&&(t.contains("sellA")||t.contains("sellB")||t.contains("sellC")));
                    response.addProperty("screen",function.equals("openTrades")?(hasTrades?"trade":"none"):function.equals("close")?"none":"dialog");response.addProperty("dialogId",dialog);
                }
                case "idleAudit" -> {
                    int idle=0;
                    for(var row:JsonParser.parseString(Files.readString(report.resolve("live-behavior-audit-20261009.json"))).getAsJsonObject().getAsJsonArray("npcs")) {
                        var source=row.getAsJsonObject();if(source.get("graphPresent").getAsBoolean()||source.get("usableTrades").getAsInt()>0)continue;
                        CompoundTag tag;try(var in=new DataInputStream(Files.newInputStream(report.resolve("native-export/npcs/"+source.get("uuid").getAsString()+".nbt")))){tag=NbtIo.read(in);}
                        tag.putUUID("UUID",UUID.randomUUID());
                        var clone=(EntityNPCInterface)EntityType.loadEntityRecursive(tag,player.serverLevel(),e->e);
                        player.closeContainer();FlashNpcCompatibility.Native.logout(player.getUUID());
                        int dialog=noppes.npcs.controllers.data.PlayerData.get(player).dialogId;
                        FlashNpcCompatibility.Native.interact(player,clone);FlashNpcCompatibility.Native.interact(player,clone);FlashNpcCompatibility.Native.openTrades(player,clone);
                        check(player.containerMenu==player.inventoryMenu,"Idle NPC opened a menu: "+source.get("name"));
                        check(noppes.npcs.controllers.data.PlayerData.get(player).dialogId==dialog,"Idle NPC changed dialogue: "+source.get("name"));
                        clone.discard();idle++;
                    }
                    check(idle==82,"Expected all 82 NPCs without usable interactions: "+idle);
                    response.addProperty("idleNpcs",idle);checks.add(Map.of("allIdleNpcs",idle,"emptyMenusOpened",0));
                }
                case "closed" -> {
                    check(player.containerMenu==player.inventoryMenu,"Closing the screen left a server trade menu open");
                    check(noppes.npcs.controllers.data.PlayerData.get(player).dialogId==-1,"Closing the screen left a server dialogue ID open");
                }
                case "costs" -> {
                    player.getInventory().clearContent();
                    var trades=npc.getPersistentData().getCompound(FlashNpcCompatibility.MARKER).getList("trades",10);recipe=trades.getCompound(0);
                    for(var field:List.of("buyA","buyB","buyC"))if(recipe.contains(field))player.getInventory().add(ItemStack.parse(player.registryAccess(),recipe.getCompound(field)).orElseThrow());
                    player.inventoryMenu.broadcastChanges();
                }
                case "purchase" -> {
                    for(var field:List.of("buyA","buyB","buyC"))if(recipe.contains(field)) {
                        var item=ItemStack.parse(player.registryAccess(),recipe.getCompound(field)).orElseThrow();
                        check(player.getInventory().items.stream().noneMatch(s->ItemStack.isSameItemSameComponents(item,s)&&!s.isEmpty()),"Trade failed to consume "+field);
                    }
                    for(var field:List.of("sellA","sellB","sellC"))if(recipe.contains(field)) {
                        var item=ItemStack.parse(player.registryAccess(),recipe.getCompound(field)).orElseThrow();
                        int count=player.getInventory().items.stream().filter(s->ItemStack.isSameItemSameComponents(item,s)).mapToInt(ItemStack::getCount).sum();
                        for(var drop:player.serverLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,player.getBoundingBox().inflate(8)))if(player.getUUID().equals(drop.getTarget())&&ItemStack.isSameItemSameComponents(item,drop.getItem()))count+=drop.getItem().getCount();
                        check(count==item.getCount(),"Trade failed to deliver "+field+": "+count);
                    }
                }
                case "lutTeleport" -> {
                    // Vanilla tp centres integer X/Z arguments within their blocks.
                    check(Math.abs(player.getX()-(request.get("x").getAsDouble()+0.5))<0.001&&Math.abs(player.getY()-39)<0.001&&Math.abs(player.getZ()-(request.get("z").getAsDouble()+0.5))<0.001,"Lut's saved teleport did not execute; actual="+player.position()+" nativeDialog="+noppes.npcs.controllers.data.PlayerData.get(player).dialogId);
                }
                case "finish" -> {
                    Files.writeString(report.resolve("runtime-multiplayer-server.json"),NpcRuntimeVerification.GSON.toJson(Map.of("passed",true,"dedicatedServer",true,"blockmigratorLoaded",false,"actions",checks)));
                    server.halt(false);
                }
                default -> throw new IllegalArgumentException("Unknown test action");
            }
            response.addProperty("passed",true);checks.add(Map.of("sequence",sequence,"action",request.get("action").getAsString()));
        }catch(Throwable error){response.addProperty("passed",false);response.addProperty("failure",error.toString());Files.writeString(report.resolve("runtime-multiplayer-server-failure.txt"),error.toString());}
        Files.writeString(report.resolve("multiplayer-response.json"),response.toString());
    }
}
