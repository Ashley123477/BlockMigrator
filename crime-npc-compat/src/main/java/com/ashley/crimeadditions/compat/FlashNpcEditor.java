package com.ashley.crimeadditions.compat;

import com.google.gson.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.network.PacketDistributor;
import noppes.npcs.controllers.DialogController;
import noppes.npcs.controllers.data.*;
import noppes.npcs.entity.EntityNPCInterface;

/** Server authority for wand editing, optimistic concurrency and durable recovery copies. */
public final class FlashNpcEditor {
    public record Session(UUID npc,UUID token,long revision,long expires) {}
    private static final Map<UUID,Session> sessions=new HashMap<>();
    public static void clear(){sessions.clear();}
    public static void logout(UUID player){sessions.remove(player);}
    public static boolean allowed(ServerPlayer player,EntityNPCInterface npc){
        return FlashNpcCompatibility.Native.editor(player)&&npc.isAlive()&&npc.level()==player.level()&&npc.distanceToSqr(player)<=64&&npc.getPersistentData().contains(FlashNpcCompatibility.MARKER);
    }
    public static void request(ServerPlayer player,FlashNpcNetwork.EditorRequest request){
        var entity=player.serverLevel().getEntity(request.entityId());
        if(!(entity instanceof EntityNPCInterface npc)||!npc.getUUID().equals(request.npc())||!allowed(player,npc)){reply(player,request.npc(),null,null,"Hold the NPC Wand in creative mode as a level-4 operator, within eight blocks of this NPC.");return;}
        try {
            sessions.entrySet().removeIf(e->e.getValue().expires()<System.currentTimeMillis());
            var session=new Session(npc.getUUID(),UUID.randomUUID(),npc.getPersistentData().getCompound(FlashNpcCompatibility.MARKER).getLong("editRevision"),System.currentTimeMillis()+30*60*1000L);
            sessions.put(player.getUUID(),session);reply(player,npc.getUUID(),session,snapshot(npc),"");
        }catch(Exception error){reply(player,npc.getUUID(),null,null,message(error));}
    }
    public static CompoundTag snapshot(EntityNPCInterface npc){var marker=npc.getPersistentData().getCompound(FlashNpcCompatibility.MARKER);var out=FlashNpcEditorData.snapshot(marker);var s=out.getCompound("settings");if(!marker.contains("settings")&&s.getInt("originX")==0&&s.getInt("originY")==0&&s.getInt("originZ")==0){s.putInt("originX",npc.blockPosition().getX());s.putInt("originY",npc.blockPosition().getY());s.putInt("originZ",npc.blockPosition().getZ());}return out;}
    public static void save(ServerPlayer player,FlashNpcNetwork.EditorSave request){
        var entity=player.serverLevel().getEntity(request.npc());var session=sessions.get(player.getUUID());
        if(!(entity instanceof EntityNPCInterface npc)||session==null||!session.npc().equals(request.npc())||!session.token().equals(request.token())||session.expires()<System.currentTimeMillis()||!allowed(player,npc)){
            reply(player,request.npc(),session,null,"The editor session expired or you no longer have permission. Reopen the wand editor.");return;
        }
        try {
            apply(player,npc,session,request.revision(),FlashNpcEditorData.decode(request.data()));
            var next=new Session(npc.getUUID(),session.token(),session.revision()+1,System.currentTimeMillis()+30*60*1000L);sessions.put(player.getUUID(),next);reply(player,npc.getUUID(),next,snapshot(npc),"");
        }catch(Exception error){reply(player,npc.getUUID(),session,null,message(error));}
    }
    /** The packet handler and native verifier use exactly the same guarded mutation path. */
    public static void apply(ServerPlayer player,EntityNPCInterface npc,Session session,long revision,CompoundTag proposed)throws Exception{
        FlashNpcEditorData.require(allowed(player,npc),"You no longer have permission to edit this NPC");
        var marker=npc.getPersistentData().getCompound(FlashNpcCompatibility.MARKER);
        FlashNpcEditorData.require(session.npc().equals(npc.getUUID())&&revision==session.revision()&&revision==marker.getLong("editRevision"),"Another editor saved this NPC. Reload before saving; your draft has been kept.");
        var edited=FlashNpcEditorData.validate(proposed);validateItems(player,marker,edited);
        JsonObject graph=edited.getString("graph").isEmpty()?null:FlashNpcEditorData.graph(edited.getString("graph"));
        if(graph!=null)for(var entry:graph.getAsJsonObject("nodes").entrySet()){
            var node=entry.getValue().getAsJsonObject();if(FlashNpcEditorData.action(node).equals("setblock")){
                var reader=new com.mojang.brigadier.StringReader(FlashNpcEditorData.arguments(node)[3]);
                net.minecraft.commands.arguments.blocks.BlockStateParser.parseForBlock(player.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.BLOCK),reader,false);
                FlashNpcEditorData.require(!reader.canRead(),"Unexpected text after block state");
            }
        }
        // Never allow submitted dialog IDs to take ownership of another NPC/global record.
        var oldGraph=FlashNpcEditorData.graphText(marker).isEmpty()?null:JsonParser.parseString(FlashNpcEditorData.graphText(marker)).getAsJsonObject();
        if(graph!=null)for(var entry:graph.getAsJsonObject("nodes").entrySet()){
            var previous=oldGraph==null?null:oldGraph.getAsJsonObject("nodes").getAsJsonObject(entry.getKey());
            entry.getValue().getAsJsonObject().addProperty("dialogId",previous!=null&&previous.has("dialogId")?previous.get("dialogId").getAsInt():-1);
        }
        var before=new CompoundTag();npc.saveWithoutId(before);
        var archive=new CompoundTag();archive.putString("npc",npc.getUUID().toString());archive.putString("editor",player.getUUID().toString());archive.putString("at",Instant.now().toString());archive.putLong("revision",revision);archive.put("before",before);archive.put("requested",FlashNpcEditorData.wire(edited));
        Path dir=player.getServer().getWorldPath(LevelResource.ROOT).resolve("crimeadditions/npc-editor-backups").resolve(npc.getUUID().toString());Files.createDirectories(dir);
        Path temp=Files.createTempFile(dir,"revision-"+revision+"-",".pending"),backup=temp.resolveSibling(temp.getFileName().toString().replace(".pending",".nbt"));
        try{NbtIo.writeCompressed(archive,temp);Files.move(temp,backup,StandardCopyOption.ATOMIC_MOVE);}finally{Files.deleteIfExists(temp);}
        if(graph!=null){allocateDialogs(player,npc,graph);edited.putString("graph",graph.toString());}
        if(!marker.contains("originalGraph"))marker.put("originalGraph",marker.contains("graph")?marker.get("graph").copy():net.minecraft.nbt.StringTag.valueOf(""));
        for(String key:List.of("settings","trades","textColor"))marker.put(key,edited.get(key).copy());marker.putByteArray("graph",edited.getString("graph").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        marker.putLong("editRevision",revision+1);marker.putString("lastEditedBy",player.getUUID().toString());marker.putString("lastEditedAt",Instant.now().toString());marker.putInt("originTicks",0);
        var s=edited.getCompound("settings");var origin=new CompoundTag();for(String a:List.of("X","Y","Z"))origin.putInt(a,s.getInt("origin"+a));marker.put("activeOrigin",origin);
        String pose=s.getString("pose");if(!pose.equals("native"))npc.ais.setAnimation(pose.equals("crouching")?4:pose.equals("sitting")?1:pose.equals("source")?(marker.getCompound("source").getBoolean("crouching")?4:marker.getCompound("source").getBoolean("sitting")?1:0):0);
        FlashNpcCompatibility.Native.invalidate(npc.getUUID());npc.updateAI=true;npc.addRegularEntries();FlashNpcCompatibility.Native.preserveAI(npc);npc.refreshDimensions();npc.updateClient=true;
        PacketDistributor.sendToPlayersTrackingEntity(npc,new FlashNpcNetwork.Geometry(npc.getId(),FlashNpcCompatibility.Native.geometry(marker)));
    }
    private static void validateItems(ServerPlayer player,CompoundTag old,CompoundTag edited){
        var recipes=edited.getList("trades",Tag.TAG_COMPOUND);var originals=old.getList("trades",Tag.TAG_COMPOUND);
        for(int i=0;i<recipes.size();i++){
            var recipe=recipes.getCompound(i);boolean in=false,out=false;
            for(String key:recipe.getAllKeys()){
                var stack=ItemStack.parse(player.registryAccess(),recipe.getCompound(key)).orElseThrow(()->new IllegalArgumentException("Invalid item/components in "+key));
                FlashNpcEditorData.require(!stack.isEmpty()&&stack.getCount()>0&&stack.getCount()<=99,"Item counts must be 1–99");
                if(key.startsWith("buy"))in=true;else out=true;
            }
            // Approved omission rows may remain disabled without forcing invented replacements.
            boolean archived=originals.stream().anyMatch(t->t.equals(recipe));
            FlashNpcEditorData.require((in&&out)||archived,"Trade "+(i+1)+" needs at least one cost and one output, or remove that row");
        }
    }
    private static void allocateDialogs(ServerPlayer player,EntityNPCInterface npc,JsonObject graph){
        var controller=DialogController.instance;String title="CrimeAdditions_"+npc.getUUID();DialogCategory category=null;
        for(var candidate:controller.categories.values())if(candidate.title.equals(title)){category=candidate;break;}
        for(var entry:graph.getAsJsonObject("nodes").entrySet()){
            var node=entry.getValue().getAsJsonObject();int id=node.get("dialogId").getAsInt();if(id>=0&&controller.get(id)!=null)continue;
            if(category==null){category=new DialogCategory();category.title=title;controller.saveCategory(player.registryAccess(),category);}
            var dialog=new Dialog(category);dialog.title=npc.getUUID()+"/"+entry.getKey();dialog.text=node.get("text").getAsString();
            var saved=controller.saveDialog(player.registryAccess(),category,dialog);node.addProperty("dialogId",saved.id);
        }
    }
    private static void reply(ServerPlayer player,UUID npc,Session session,CompoundTag data,String error){
        try{PacketDistributor.sendToPlayer(player,new FlashNpcNetwork.EditorState(npc,session==null?new UUID(0,0):session.token(),session==null?-1:session.revision(),data==null?new byte[0]:FlashNpcEditorData.encode(data),error));}
        catch(Exception failure){org.slf4j.LoggerFactory.getLogger(FlashNpcEditor.class).error("Could not return NPC editor response",failure);}
    }
    private static String message(Exception error){String text=error.getMessage();return text==null?error.getClass().getSimpleName():text.substring(0,Math.min(text.length(),240));}
}
