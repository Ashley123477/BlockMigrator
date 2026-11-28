package com.ashley.npcverification;
import com.ashley.crimeadditions.compat.*;
import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import noppes.npcs.entity.EntityNPCInterface;
@EventBusSubscriber(modid="npcverification")
public final class NpcEditorUxServerChecks {
    static final Path out=Path.of(System.getProperty("npc.root")).resolve("outputs/npc-editor-ux-20261010");
    static MinecraftServer server;static EntityNPCInterface npc;static CompoundTag before,source;static int sequence;
    @SubscribeEvent public static void start(net.neoforged.neoforge.event.server.ServerStartedEvent event)throws Exception{if(!System.getProperty("npc.phase","").equals("editor-ux-server"))return;server=event.getServer();NpcEditorServerChecks.server=server;NpcEditorServerChecks.check(!net.neoforged.fml.ModList.get().isLoaded("blockmigrator"),"BlockMigrator loaded");Files.writeString(out.resolve("editor-ready.json"),"{}");}
    @SubscribeEvent public static void tick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event)throws Exception{
        if(server==null||server.getPlayerList().getPlayers().isEmpty())return;Path p=out.resolve("editor-command.json");if(!Files.exists(p))return;JsonObject request;try{request=JsonParser.parseString(Files.readString(p)).getAsJsonObject();}catch(Exception e){return;}int next=request.get("sequence").getAsInt();if(next<=sequence)return;sequence=next;var reply=new JsonObject();reply.addProperty("sequence",sequence);
        try{var player=server.getPlayerList().getPlayers().getFirst();switch(request.get("action").getAsString()){
            case "billy"->{NpcEditorServerChecks.prepare(player);npc=NpcEditorServerChecks.cloneNpc("f45aaca8-939c-42a9-9375-044646b2b37b",UUID.fromString("bc000020-0000-4000-8000-000000000020"));before=FlashNpcEditor.snapshot(npc);source=npc.getPersistentData().getCompound(FlashNpcCompatibility.MARKER).getCompound("source").copy();reply.addProperty("entityId",npc.getId());reply.addProperty("uuid",npc.getUUID().toString());}
            case "previewed"->{NpcEditorServerChecks.check(FlashNpcEditor.snapshot(npc).equals(before),"Browsing/preview changed NPC data");NpcEditorServerChecks.check(player.getX()==0.5&&player.getY()==121&&player.getZ()==0.5,"Preview teleported player");NpcEditorServerChecks.check(server.getScoreboard().getObjective("BanjoHunt")==null,"Preview created a scoreboard");}
            case "saved"->{var marker=npc.getPersistentData().getCompound(FlashNpcCompatibility.MARKER);NpcEditorServerChecks.check(marker.getLong("editRevision")==1,"Real GUI save failed");var expected=before.copy();var graph=JsonParser.parseString(expected.getString("graph")).getAsJsonObject();graph.getAsJsonObject("nodes").getAsJsonObject("1/0").addProperty("response","UX verification: Thanks for helping find my banjo.");expected.putString("graph",graph.toString());NpcEditorServerChecks.check(FlashNpcEditor.snapshot(npc).equals(expected),"GUI changed unexpected graph/settings fields");NpcEditorServerChecks.check(source.equals(marker.getCompound("source")),"Original source changed");}
            case "finish"->{Files.writeString(out.resolve("server-verification.json"),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("passed",true,"blockMigratorLoaded",false,"previewReadOnly",true,"realGuiSave",true,"originalSourceExact",true)));reply.addProperty("stop",true);server.saveEverything(false,true,true);}
            default->throw new IllegalArgumentException("Unknown UX command");}
            reply.addProperty("passed",true);
        }catch(Throwable e){e.printStackTrace();reply.addProperty("passed",false);reply.addProperty("error",e.toString());}Files.writeString(out.resolve("editor-response.json"),reply.toString());if(reply.has("stop")){server.halt(false);server=null;}
    }
}
