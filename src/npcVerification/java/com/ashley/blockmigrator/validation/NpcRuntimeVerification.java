package com.ashley.npcverification;

import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.*;
import noppes.npcs.entity.EntityNPCInterface;
import noppes.npcs.controllers.data.*;

/** Separate test mod. Never packaged in either production artifact. */
@Mod("npcverification")
public final class NpcRuntimeVerification {
    static final Gson GSON=new GsonBuilder().setPrettyPrinting().create();
    static Path root=Path.of(System.getProperty("npc.root")), report=root.resolve("reports/flashnpcs-20261007");
    public NpcRuntimeVerification(){net.minecraft.SharedConstants.IS_RUNNING_IN_IDE=false;System.setProperty("neoforge.enableGameTest","false");System.out.println("NPC_VERIFIER_CONSTRUCTED");NeoForge.EVENT_BUS.register(this);}
    @SubscribeEvent public void before(ServerAboutToStartEvent e){net.minecraft.SharedConstants.IS_RUNNING_IN_IDE=false;System.setProperty("neoforge.enableGameTest","false");}
    @SubscribeEvent public void started(ServerStartedEvent event)throws Exception {
        String phase=System.getProperty("npc.phase","export");
        System.out.println("NPC_VERIFIER_START "+phase);
        try {
            if(phase.equals("export"))export(event.getServer().overworld());
            else if(phase.equals("release-first-load-behavior8")){export(event.getServer().overworld());verify(event.getServer().overworld(),phase);}
            else if(phase.equals("gas-pumps"))GasPumpRuntimeChecks.run(event.getServer());
            else if(phase.equals("geometry"))GeometryRuntimeChecks.run(event.getServer());
            else if(phase.startsWith("neon"))Class.forName("com.ashley.npcverification.NeonRuntimeChecks").getMethod("start",net.minecraft.server.MinecraftServer.class).invoke(null,event.getServer());
            else if(phase.equals("geometry-join"))GeometryJoinChecks.run(event.getServer());
            // Keep Create verification types unlinked until all mod registration has completed.
            else if(phase.startsWith("train-doors"))Class.forName("com.ashley.npcverification.TrainDoorRuntimeChecks").getMethod("run",net.minecraft.server.MinecraftServer.class).invoke(null,event.getServer());
            else if(!phase.equals("client")&&!phase.equals("multiplayer")&&!phase.startsWith("editor"))verify(event.getServer().overworld(),phase);
        } catch(Throwable error) {
            System.err.println("NPC_VERIFIER_START_FAILURE "+error);error.printStackTrace();
            Files.writeString(report.resolve("runtime-"+phase+"-failure.txt"),error.toString());throw error;
        } finally {if(!phase.equals("client")&&!phase.equals("multiplayer")&&!phase.startsWith("neon")&&!phase.startsWith("editor")&&!phase.equals("gas-pumps")&&!phase.equals("geometry-join")&&(phase.equals("export")||!pending))event.getServer().halt(false);}
    }
    static void export(ServerLevel level)throws Exception {com.ashley.blockmigrator.migration.compat.FlashNpcExport.export(level,root,report);}
    static void verify(ServerLevel level,String phase)throws Exception {
        Files.writeString(report.resolve("runtime-"+phase+"-progress.json"),"{\"stage\":\"loading_chunks\"}");
        JsonArray manifest=JsonParser.parseString(Files.readString(report.resolve("native-export/manifest.json"))).getAsJsonArray();
        List<Map<String,Object>> checks=new ArrayList<>();Set<UUID> seen=new HashSet<>();
        for(var element:manifest) {
            var row=element.getAsJsonObject();if(!row.get("outcome").getAsString().equals("converted"))continue;
            UUID id=UUID.fromString(row.get("uuid").getAsString());require(seen.add(id),"Duplicate manifest UUID");
            // Load actual persisted region chunks before finding the entity, including remote NPCs.
            CompoundTag expected;
            try(var input=new DataInputStream(Files.newInputStream(report.resolve("native-export/npcs/"+id+".nbt")))){expected=NbtIo.read(input);}
            var pos=expected.getList("Pos",6);int cx=(int)Math.floor(pos.getDouble(0)/16),cz=(int)Math.floor(pos.getDouble(2)/16);
            level.setChunkForced(cx,cz,true);level.getChunk(cx,cz);
        }
        // Entity-region IO is asynchronous; verification is continued on the server tick.
        pendingLevel=level;pendingPhase=phase;pendingManifest=manifest;pendingTicks=0;
        pending=true;
        Files.writeString(report.resolve("runtime-"+phase+"-progress.json"),"{\"stage\":\"waiting_for_ticks\"}");
    }
    static boolean pending;static ServerLevel pendingLevel;static String pendingPhase;static JsonArray pendingManifest;static int pendingTicks;
    @SubscribeEvent public void stopping(ServerStoppingEvent e){System.out.println("NPC_VERIFIER_STOP pending="+pending+" ticks="+pendingTicks);}
    @SubscribeEvent public void tick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event)throws Exception {
        if(pending&&pendingTicks==0)System.out.println("NPC_VERIFIER_TICK_STARTED");
        if(!pending||++pendingTicks<60)return;
        try {
            int checked=0;List<String> missing=new ArrayList<>();
            for(var element:pendingManifest) {
                var row=element.getAsJsonObject();if(!row.get("outcome").getAsString().equals("converted"))continue;
                UUID id=UUID.fromString(row.get("uuid").getAsString());var entity=pendingLevel.getEntity(id);
                if(!(entity instanceof EntityNPCInterface npc)){missing.add(id.toString());continue;}
                CompoundTag expected;
                try(var input=new DataInputStream(Files.newInputStream(report.resolve("native-export/npcs/"+id+".nbt")))){expected=NbtIo.read(input);}
                var original=expected.getCompound("NeoForgeData").getCompound("crimeadditions:flashnpc").getCompound("source");
                require(npc.getPersistentData().contains("crimeadditions:flashnpc"),"Bridge marker "+id);
                require(npc.display.getName().equals(row.get("name").getAsString()),"Name persists "+id);
                require(npc.ais.getAnimation()==expected.getInt("MoveState"),"Pose persists "+id);
                require(npc.currentAnimation==npc.ais.getAnimation(),"Server animation synchronizes "+id);
                if(id.toString().equals("55309ed8-f269-48ca-87af-96700a5f81f8")&&expected.getString("SkinUrl").isEmpty()) {
                    // Source placed record was empty; the exact archived Hank template supplies the approved recovery.
                    expected=expected.copy();expected.putString("SkinUrl",com.ashley.crimeadditions.compat.FlashNpcCompatibility.Native.HANK_SKIN);expected.putByte("UsingSkinUrl",(byte)1);
                }
                require(npc.display.getSkinUrl().equals(expected.getString("SkinUrl")),"Skin URL persists "+id);
                require(npc.getUUID().equals(original.getUUID("UUID")),"UUID persists "+id);
                var p=original.getList("Pos",6);require(Math.abs(npc.getX()-p.getDouble(0))<1&&Math.abs(npc.getY()-p.getDouble(1))<1&&Math.abs(npc.getZ()-p.getDouble(2))<1,"Position persists "+id+": "+npc.position()+" vs "+p);
                require(npc.getPersistentData().getCompound("crimeadditions:flashnpc").getCompound("source").equals(original),"Recovery source changed "+id);
                require(npc.display.getShowName()==expected.getInt("ShowName"),"Name visibility persists "+id);
                require(Math.abs(npc.getBbWidth()-0.6f)<0.0001&&Math.abs(npc.getBbHeight()-(original.getBoolean("crouching")?1.5f:original.getBoolean("sitting")?1.3f:1.8f))<0.0001,"Source hitbox persists "+id);
                require(npc.getSoundSource()==net.minecraft.sounds.SoundSource.PLAYERS,"Source sound category "+id);
                require(npc.getAttributeBaseValue(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH)==20,"Source max health "+id);
                require(npc.getAttributeBaseValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED)==0.2,"Source movement speed "+id);
                require(npc.getAttributeBaseValue(net.minecraft.world.entity.ai.attributes.Attributes.GRAVITY)==0.08,"Source gravity "+id);
                require(npc.getAttributeBaseValue(net.minecraft.world.entity.ai.attributes.Attributes.STEP_HEIGHT)==0.6,"Source step height "+id);
                var rotation=original.getList("Rotation",5);require(Math.abs(net.minecraft.util.Mth.wrapDegrees(npc.getYRot()-rotation.getFloat(0)))<0.01&&Math.abs(npc.getXRot()-rotation.getFloat(1))<0.01,"Rotation persists without nearby players "+id+": "+npc.getYRot()+","+npc.getXRot()+" vs "+rotation);
                require(npc.getHealth()==original.getFloat("Health"),"Health persists "+id);
                CompoundTag actual=new CompoundTag();npc.saveWithoutId(actual);
                for(String field:List.of("Weapons","Armor","SpawnCycle","TraderCurrency","TraderSold","HealthRegen","CombatRegen","Texture","UsingSkinUrl"))
                    require(Objects.equals(actual.get(field),expected.get(field)),"Native field persists "+field+"/"+id+": "+actual.get(field)+" vs "+expected.get(field));
                checked++;
            }
            Files.writeString(report.resolve("runtime-"+pendingPhase+"-persistence.json"),GSON.toJson(Map.of("checked",checked,"missing",missing,"fields",List.of("UUID","Name","ShowName","SkinUrl","MoveState","source","Pos","Rotation","Health","Weapons","Armor","SpawnCycle","TraderCurrency","TraderSold","HealthRegen","CombatRegen","Texture","UsingSkinUrl","poseHitbox","soundCategory"),"passed",missing.isEmpty())));
            if(pendingPhase.contains("without"))require(!net.neoforged.fml.ModList.get().isLoaded("blockmigrator"),"Removal test still loaded BlockMigrator");
            if(pendingPhase.contains("behavior")) {
                var behavior=NpcBehaviorChecks.run(pendingLevel,pendingManifest,report);
                Files.writeString(report.resolve("runtime-"+pendingPhase+"-behavior.json"),GSON.toJson(behavior));
                require(Boolean.TRUE.equals(behavior.get("passed")),"Behavior references failed: "+behavior);
            }
            Files.writeString(report.resolve("runtime-"+pendingPhase+".json"),GSON.toJson(Map.of("checked",checked,"missing",missing,"blockmigratorLoaded",net.neoforged.fml.ModList.get().isLoaded("blockmigrator"),"passed",missing.isEmpty())));
            require(missing.isEmpty(),"Missing persisted NPCs "+missing);System.out.println("NPC_RESTART_PASS "+pendingPhase+" "+checked);
        } catch(Throwable error) {
            Files.writeString(report.resolve("runtime-"+pendingPhase+"-failure.txt"),error.toString());throw error;
        } finally {pending=false;event.getServer().halt(false);}
    }
    static String text(String raw){return raw.replace("@npc","{npc}").replace("@p","{player}");}
    static CompoundTag at(CompoundTag root,String path){Tag current=root;for(String segment:path.split("/"))if(!segment.isEmpty())current=current instanceof CompoundTag c?c.get(segment):((ListTag)current).get(Integer.parseInt(segment));return (CompoundTag)current;}
    static void require(boolean check,String message){if(!check)throw new IllegalStateException(message);}
}
