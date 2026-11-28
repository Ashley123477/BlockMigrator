package com.ashley.blockmigrator.migration.compat;

import java.nio.file.*;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import dev.ftb.mods.ftblibrary.snbt.SNBT;

/** Preserves source quest definitions and audits their item references with the same item pipeline. */
final class FlashNpcQuestExport {
    static Map<String,String> approved=Map.of();
    static void export(ServerLevel level,Path root,Path report)throws Exception {
        var decisions=com.google.gson.JsonParser.parseString(Files.readString(report.resolve("decisions.json"))).getAsJsonObject();
        Map<String,String> choices=new HashMap<>();if(decisions.has("approvedQuestOmittedStacks"))for(var entry:decisions.getAsJsonObject("approvedQuestOmittedStacks").entrySet())choices.put(entry.getKey(),entry.getValue().getAsString());approved=Map.copyOf(choices);
        Path source=root.getParent().resolve("Server Files 1.18.2/config/ftbquests/quests");
        Path originals=report.resolve("original-files/source/config/ftbquests/quests");
        Path output=report.resolve("native-export/quests");
        List<Map<String,Object>> ledger=new ArrayList<>();
        Map<String,CompoundTag> documents=new LinkedHashMap<>(),quests=new LinkedHashMap<>();
        Map<String,String> objectToQuest=new HashMap<>();Set<String> selected=new LinkedHashSet<>();
        try(var files=Files.walk(source)) {
            for(Path file:files.filter(p->p.toString().endsWith(".snbt")).sorted().toList()) {
                var document=SNBT.tryRead(file);if(document==null)throw new IllegalStateException("Invalid source quest file "+file);
                documents.put(source.relativize(file).toString().replace('\\','/'),document);
                for(var tag:document.getList("quests",10)) {
                    var quest=(CompoundTag)tag;String id=quest.getString("id");quests.put(id,quest);indexIds(quest,id,objectToQuest);
                }
            }
        }
        var refs=com.google.gson.JsonParser.parseString(Files.readString(report.resolve("ftb-references.json"))).getAsJsonArray();
        for(var ref:refs) {
            String id=ref.getAsJsonObject().get("id").getAsString(),parent=objectToQuest.get(id);
            if(parent==null)throw new IllegalStateException("Missing source quest object "+id);selected.add(parent);
        }
        for(boolean changed=true;changed;) {
            changed=false;for(String id:new ArrayList<>(selected))for(Tag dependency:quests.get(id).getList("dependencies",8)) {
                String parent=objectToQuest.get(dependency.getAsString());
                if(parent==null)throw new IllegalStateException("Missing prerequisite "+dependency+" for "+id);
                if(selected.add(parent))changed=true;
            }
        }
        List<Map<String,Object>> selection=new ArrayList<>();
        try(var files=Files.walk(source)) {
            for(Path file:files.filter(p->p.toString().endsWith(".snbt")).sorted().toList()) {
                Path rel=source.relativize(file),backup=originals.resolve(rel),dest=output.resolve(rel);
                Files.createDirectories(backup.getParent());
                if(Files.exists(backup)&&!Arrays.equals(Files.readAllBytes(backup),Files.readAllBytes(file)))throw new IllegalStateException("Archived quest source changed: "+rel);
                if(!Files.exists(backup))Files.copy(file,backup);
                CompoundTag data=SNBT.tryRead(file);if(data==null)throw new IllegalStateException("Invalid source SNBT "+rel);
                if(data.contains("quests",9)) {
                    var retained=new ListTag();for(Tag tag:data.getList("quests",10))if(selected.contains(((CompoundTag)tag).getString("id")))retained.add(tag);
                    if(retained.isEmpty())continue;data.put("quests",retained);
                    selection.add(Map.of("file",rel.toString(),"quests",retained.stream().map(t->((CompoundTag)t).getString("id")).toList()));
                }
                walk(level,data,rel.toString().replace('\\','/'),ledger);
                Files.createDirectories(dest.getParent());SNBT.tryWrite(dest,data);
                if(SNBT.tryRead(dest)==null)throw new IllegalStateException("Quest native SNBT roundtrip "+rel);
            }
        }
        Files.writeString(report.resolve("quest-item-ledger.json"),FlashNpcExport.GSON.toJson(ledger));
        if(ledger.stream().anyMatch(row->row.get("status").toString().startsWith("deferred")))throw new IllegalStateException("Unresolved linked quest item difference; candidates archived but deployment export refused");
        Files.writeString(report.resolve("quest-selection.json"),FlashNpcExport.GSON.toJson(Map.of("referencedObjects",refs.size(),"questsIncludingPrerequisites",selected.size(),"chapters",selection)));
    }
    static void indexIds(Tag tag,String parent,Map<String,String> index) {
        if(tag instanceof CompoundTag c){if(c.contains("id",8)&&c.getString("id").matches("[0-9A-F]{16}"))index.put(c.getString("id"),parent);for(String key:c.getAllKeys())indexIds(c.get(key),parent,index);}
        else if(tag instanceof ListTag list)for(Tag child:list)indexIds(child,parent,index);
    }
    static void walk(ServerLevel level,Tag tag,String path,List<Map<String,Object>> ledger) {
        if(tag instanceof CompoundTag compound) {
            for(String key:new ArrayList<>(compound.getAllKeys())) {
                Tag value=compound.get(key);String at=path+"/"+key;
                if(key.equals("emergency_items")&&value instanceof ListTag list) {
                    for(int i=0;i<list.size();i++) {
                        CompoundTag wrapper=new CompoundTag();wrapper.put("item",list.get(i).copy());
                        walk(level,wrapper,at+"/"+i,ledger);list.set(i,wrapper.get("item"));
                    }
                    continue;
                }
                boolean item=key.equals("item")||key.equals("icon")||key.equals("emergency_items");
                if(item&&(value instanceof StringTag||value instanceof CompoundTag c&&c.contains("id",8)&&c.getString("id").contains(":"))) {
                    CompoundTag old;
                    if(value instanceof StringTag text) {
                        if(!text.getAsString().matches("[a-z0-9_.-]+:[a-z0-9_./-]+"))continue;
                        old=new CompoundTag();old.putString("id",text.getAsString());old.putByte("Count",(byte)1);
                    }else old=((CompoundTag)value).copy();
                    ListTag converted=new ListTag();List<String> issues=new ArrayList<>();List<Map<String,Object>> row=new ArrayList<>();
                    FlashNpcMigration.addItem(level,old,converted,0,issues,row,at);
                    for(var entry:row) {var evidence=new LinkedHashMap<String,Object>(entry);evidence.put("ownerId",compound.getString("id"));
                        if(converted.isEmpty()&&old.toString().equals(approved.get(at)))evidence.put("status","approved_omission");ledger.add(evidence);}
                    if(converted.isEmpty()&&old.toString().equals(approved.get(at))) {
                        if(key.equals("icon"))compound.remove(key);
                        else if(key.equals("item")&&compound.getString("type").equals("item")&&at.contains("/rewards/"))compound.putBoolean("flashOmittedReward",true);
                        else throw new IllegalStateException("Unsupported quest omission scope "+at);
                        continue;
                    }
                    // Unavailable content stays in the candidate until a user decision is recorded.
                    if(!converted.isEmpty()) {var target=converted.getCompound(0).copy();target.remove("Slot");compound.put(key,target);}
                } else walk(level,value,at,ledger);
            }
        } else if(tag instanceof ListTag list) {
            for(int i=0;i<list.size();i++)walk(level,list.get(i),path+"/"+i,ledger);
            for(int i=list.size()-1;i>=0;i--)if(list.get(i) instanceof CompoundTag c&&c.getBoolean("flashOmittedReward"))list.remove(i);
        }
    }
}
