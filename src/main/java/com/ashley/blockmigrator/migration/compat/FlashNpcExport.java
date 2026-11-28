package com.ashley.blockmigrator.migration.compat;
import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import noppes.npcs.entity.EntityNPCInterface;
import noppes.npcs.controllers.data.*;
/** Explicit export command adapter. All native classes are accessed only with CustomNPCs installed. */
public final class FlashNpcExport {
    static final Gson GSON=new GsonBuilder().setPrettyPrinting().create();
    public static void export(ServerLevel level,Path root,Path report)throws Exception {
        Path out=report.resolve("native-export");Files.createDirectories(out.resolve("npcs"));Files.createDirectories(out.resolve("dialogs"));
        JsonObject graphs=JsonParser.parseString(Files.readString(report.resolve("dialogue-graph.json"))).getAsJsonObject();
        JsonObject previous=Files.exists(out.resolve("graphs.json"))?JsonParser.parseString(Files.readString(out.resolve("graphs.json"))).getAsJsonObject():new JsonObject();
        java.util.Set<Integer> occupied=new java.util.HashSet<>();
        occupied.addAll(noppes.npcs.controllers.DialogController.instance.dialogs.keySet());
        int id=10000, dialogueCount=0;
        for(var entry:graphs.entrySet()) {
            JsonObject graph=entry.getValue().getAsJsonObject();
            for(var node:graph.getAsJsonObject("nodes").entrySet()) {
                Integer retained=null;
                if(previous.has(entry.getKey())) {
                    var old=previous.getAsJsonObject(entry.getKey()).getAsJsonObject("nodes").getAsJsonObject(node.getKey());
                    if(old==null)throw new IllegalStateException("Source dialogue structure changed; preserve old export and prepare a new migration version");
                    var comparison=old.deepCopy();comparison.remove("dialogId");
                    require(comparison.equals(node.getValue()),"Source dialogue changed "+entry.getKey()+"/"+node.getKey());
                    retained=old.get("dialogId").getAsInt();
                }
                int chosen;
                if(retained!=null) {
                    chosen=retained;var existing=noppes.npcs.controllers.DialogController.instance.get(chosen);
                    require(existing==null||existing.title.equals(entry.getKey()+"/"+node.getKey()),"Previously allocated dialogue ID belongs to another record "+chosen);
                } else {while(occupied.contains(id))id++;chosen=id++;}
                node.getValue().getAsJsonObject().addProperty("dialogId",chosen);occupied.add(chosen);dialogueCount++;
            }
            DialogCategory category=new DialogCategory();category.title="Flash_"+entry.getKey();
            for(var nodeEntry:graph.getAsJsonObject("nodes").entrySet()) {
                JsonObject node=nodeEntry.getValue().getAsJsonObject();Dialog dialog=new Dialog(category);
                dialog.id=node.get("dialogId").getAsInt();dialog.title=entry.getKey()+"/"+nodeEntry.getKey();
                dialog.text=text(node.get(node.get("top").getAsBoolean()?"text":"response").getAsString());
                int slot=0;
                for(var child:node.getAsJsonArray("children")) {
                    var cn=graph.getAsJsonObject("nodes").getAsJsonObject(child.getAsString());DialogOption option=new DialogOption();
                    option.slot=slot;option.optionType=1;option.dialogId=cn.get("dialogId").getAsInt();option.title=text(cn.get("text").getAsString());dialog.options.put(slot++,option);
                }
                CompoundTag data=dialog.save(level.registryAccess(),new CompoundTag());
                Path folder=out.resolve("dialogs").resolve(category.title);Files.createDirectories(folder);
                noppes.npcs.util.NBTJsonUtil.SaveFile(folder.resolve(dialog.id+".json").toFile(),data);
                Dialog parsed=new Dialog(category);parsed.readNBT(level.registryAccess(),noppes.npcs.util.NBTJsonUtil.LoadFile(folder.resolve(dialog.id+".json").toFile()));
                require(parsed.id==dialog.id&&parsed.options.size()==dialog.options.size(),"Native dialogue roundtrip "+dialog.id);
            }
        }
        Files.writeString(out.resolve("graphs.json"),GSON.toJson(graphs));
        JsonArray inventory=JsonParser.parseString(Files.readString(report.resolve("inventory.json"))).getAsJsonArray();List<Map<String,Object>> rows=new ArrayList<>();
        JsonObject decisions=Files.exists(report.resolve("decisions.json"))?JsonParser.parseString(Files.readString(report.resolve("decisions.json"))).getAsJsonObject():new JsonObject();
        Set<String> unavailableSkins=new HashSet<>();if(decisions.has("sourceFallbackSkinUrls"))for(var url:decisions.getAsJsonArray("sourceFallbackSkinUrls"))unavailableSkins.add(url.getAsString());FlashNpcMigration.unavailableSkinUrls=Set.copyOf(unavailableSkins);
        for(var entry:inventory) {
            var row=entry.getAsJsonObject();CompoundTag chunk;
            try(var input=new DataInputStream(Files.newInputStream(root.resolve(row.get("fixture").getAsString())))){chunk=NbtIo.read(input);}
            CompoundTag source=at(chunk,row.get("path").getAsString());String uuid=source.getUUID("UUID").toString();
            JsonObject graph=graphs.has(source.getString("dialogue"))?graphs.getAsJsonObject(source.getString("dialogue")):null;
            var result=com.ashley.blockmigrator.migration.compat.FlashNpcMigration.convert(level,source,graph);
            if(decisions.has("approvedOmittedStacks")&&decisions.getAsJsonObject("approvedOmittedStacks").has(uuid)) {
                Set<String> approved=new HashSet<>();for(var stack:decisions.getAsJsonObject("approvedOmittedStacks").getAsJsonArray(uuid))approved.add(stack.getAsString());
                var omitted=result.items().stream().filter(x->x.get("status").toString().startsWith("deferred_")).toList();
                if(!omitted.isEmpty()&&omitted.stream().allMatch(x->approved.contains(x.get("source").toString()))) {
                    result.nativeNpc().getCompound("NeoForgeData").getCompound(FlashNpcMigration.MARKER).putString("approvedItemOmissions",GSON.toJson(omitted));
                    result=new FlashNpcMigration.Result(result.nativeNpc(),result.issues().stream().map(x->x.startsWith("DEFERRED")?x.replaceFirst("DEFERRED","APPROVED_OMISSION"):x).toList(),result.items());
                }
            }
            boolean deferred=result.issues().stream().anyMatch(x->x.startsWith("DEFERRED"));
            try(var output=new DataOutputStream(Files.newOutputStream(out.resolve("npcs").resolve(uuid+".nbt")))){NbtIo.write(result.nativeNpc(),output);}
            var npc=EntityType.loadEntityRecursive(result.nativeNpc(),level,x->x);require(npc instanceof EntityNPCInterface,"Target factory "+uuid);
            var nativeNpc=(EntityNPCInterface)npc;
            require(nativeNpc.getUUID().equals(source.getUUID("UUID")),"UUID "+uuid);
            require(nativeNpc.getPersistentData().contains("crimeadditions:flashnpc"),"Recovery data "+uuid);
            require(nativeNpc.ais.getAnimation()==(source.getBoolean("crouching")?4:source.getBoolean("sitting")?1:0),"Pose "+uuid);
            require(nativeNpc.display.getShowName()==(source.getBoolean("nameVisibility")?0:1),"Name visibility "+uuid);
            require(nativeNpc.getHealth()==source.getFloat("Health"),"Health "+uuid);
            rows.add(Map.of("uuid",uuid,"name",nativeNpc.display.getName(),"dimension",row.get("dimension").getAsString(),"sourceFile",row.get("file").getAsString(),"slot",row.get("slot").getAsInt(),"path",row.get("path").getAsString(),"outcome",deferred?"deferred":"converted","issues",result.issues(),"items",result.items()));
        }
        Files.writeString(out.resolve("manifest.json"),GSON.toJson(rows));
        exportTemplates(level,report,out,graphs);
        if(net.neoforged.fml.ModList.get().isLoaded("ftblibrary"))FlashNpcQuestExport.export(level,root,report);
        Files.writeString(report.resolve("runtime-export.json"),GSON.toJson(Map.of("npc_native_roundtrips",rows.size(),"dialog_native_roundtrips",dialogueCount,"deferred",rows.stream().filter(r->r.get("outcome").equals("deferred")).count(),"passed",true)));
        System.out.println("NPC_EXPORT_PASS "+rows.size()+" NPCs; "+(dialogueCount)+" dialogues");
    }
    private static void exportTemplates(ServerLevel level,Path report,Path out,JsonObject graphs)throws Exception {
        var external=JsonParser.parseString(Files.readString(report.resolve("external-files.json"))).getAsJsonArray();
        List<Map<String,Object>> templates=new ArrayList<>();
        for(var entry:external) {
            var file=entry.getAsJsonObject();String path=file.get("file").getAsString();
            if(!file.get("side").getAsString().equals("source")||!path.contains("/flashnpcs/saves/"))continue;
            String raw=file.get("text").getAsString();var data=JsonParser.parseString(raw).getAsJsonObject();
            UUID identity=UUID.nameUUIDFromBytes(path.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            CompoundTag source=new CompoundTag();source.putString("id","flashnpcs:npc");source.putUUID("UUID",identity);
            source.putString("CustomName",net.minecraft.network.chat.Component.Serializer.toJson(net.minecraft.network.chat.Component.literal(data.get("name").getAsString()),level.registryAccess()));
            for(String key:List.of("dialogue","texture"))source.putString(key,data.get(key).getAsString());
            for(String key:List.of("nameVisibility","slim"))source.putBoolean(key,data.get(key).getAsBoolean());
            source.putBoolean("sitting",data.get("pose").getAsString().equals("sitting"));source.putBoolean("crouching",data.get("pose").getAsString().equals("crouching"));
            source.putInt("textColor",data.get("textColor").getAsInt());source.putFloat("Health",20);source.putShort("Air",(short)300);source.putShort("Fire",(short)-1);
            source.put("origin",new CompoundTag());ListTag pos=new ListTag(),motion=new ListTag(),rotation=new ListTag();
            for(int i=0;i<3;i++){pos.add(DoubleTag.valueOf(0));motion.add(DoubleTag.valueOf(0));}for(int i=0;i<2;i++)rotation.add(FloatTag.valueOf(0));
            source.put("Pos",pos);source.put("Motion",motion);source.put("Rotation",rotation);
            source.put("Offers",TagParser.parseTag(data.get("trades").getAsString()));
            ListTag hands=new ListTag(),armor=new ListTag();var inventory=data.getAsJsonObject("inventory");
            for(String key:List.of("mainHand","offHand","feet","legs","chest","head")) {
                String itemId=inventory.get(key).getAsString();CompoundTag item=new CompoundTag();
                if(!itemId.equals("minecraft:empty")) {item.putString("id",itemId);item.putByte("Count",(byte)1);}
                (key.equals("mainHand")||key.equals("offHand")?hands:armor).add(item);
            }
            source.put("HandItems",hands);source.put("ArmorItems",armor);
            String ref=source.getString("dialogue");var result=FlashNpcMigration.convert(level,source,graphs.has(ref)?graphs.getAsJsonObject(ref):null);
            var clone=result.nativeNpc().copy();clone.getCompound("NeoForgeData").getCompound(FlashNpcMigration.MARKER).putString("sourceTemplateJSON",raw);
            clone.getCompound("NeoForgeData").getCompound(FlashNpcMigration.MARKER).putString("sourceTemplatePath",path);
            var cloneController=noppes.npcs.controllers.ServerCloneController.Instance;
            if(cloneController==null)cloneController=new noppes.npcs.controllers.ServerCloneController();
            cloneController.cleanTags(clone);
            String name="Flash_"+identity.toString().replace("-","");Path folder=out.resolve("clones/9");Files.createDirectories(folder);
            noppes.npcs.util.NBTJsonUtil.SaveFile(folder.resolve(name+".json").toFile(),clone);
            CompoundTag parsed=noppes.npcs.util.NBTJsonUtil.LoadFile(folder.resolve(name+".json").toFile());
            require(EntityType.loadEntityRecursive(parsed,level,x->x) instanceof EntityNPCInterface,"Native template factory "+path);
            templates.add(Map.of("source",path,"nativeFile","clones/9/"+name+".json","name",data.get("name").getAsString(),"outcome",result.issues().stream().anyMatch(x->x.startsWith("DEFERRED"))?"deferred":"converted","issues",result.issues(),"items",result.items()));
        }
        Files.writeString(out.resolve("templates.json"),GSON.toJson(templates));
    }
    static String text(String raw){return raw.replace("@npc","{npc}").replace("@p","{player}");}
    static CompoundTag at(CompoundTag root,String path){Tag current=root;for(String segment:path.split("/"))if(!segment.isEmpty())current=current instanceof CompoundTag c?c.get(segment):((ListTag)current).get(Integer.parseInt(segment));return (CompoundTag)current;}
    static void require(boolean check,String message){if(!check)throw new IllegalStateException(message);}
}
