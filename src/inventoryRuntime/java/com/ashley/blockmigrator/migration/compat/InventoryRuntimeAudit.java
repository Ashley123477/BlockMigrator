package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.MigrationManager;
import com.ashley.blockmigrator.migration.*;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import com.google.gson.*;
import com.mojang.serialization.Dynamic;
import java.nio.file.*;
import java.io.*;
import java.util.*;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.datafix.fixes.References;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.*;

@net.neoforged.fml.common.EventBusSubscriber(modid="blockmigrator")
public final class InventoryRuntimeAudit {
    @net.neoforged.bus.api.SubscribeEvent
    public static void disableUnrelatedTestDiscovery(net.neoforged.neoforge.event.server.ServerAboutToStartEvent event) {
        SharedConstants.IS_RUNNING_IN_IDE=false;
        System.setProperty("neoforge.enableGameTest","false");
    }
    @net.neoforged.bus.api.SubscribeEvent
    public static void everyMapInventoryNativeAudit(net.neoforged.neoforge.event.server.ServerStartedEvent event)throws Exception {
        if (System.getProperty("wholeWorld.copy") != null) {
            WholeWorldConversion.run(event.getServer());
            return;
        }
        if(System.getProperty("kubejs.portLedger")!=null) {
            var serverLevel=event.getServer().overworld();var player=net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(serverLevel);
            int hookChecks=0;
            for(String block:List.of("minecraft:wheat","minecraft:moss_block","minecraft:carrots")) {
                var state=BuiltInRegistries.BLOCK.get(ResourceLocation.parse(block)).defaultBlockState();
                var bone=new net.neoforged.neoforge.event.entity.player.BonemealEvent(player,serverLevel,new BlockPos(0,65,0),state,new ItemStack(net.minecraft.world.item.Items.BONE_MEAL));
                net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(bone);
                boolean blocked=!block.equals("minecraft:carrots");
                if(bone.isCanceled()!=blocked)throw new IllegalStateException("Bone meal restriction failed for "+block);
                hookChecks++;
            }
            for(String block:List.of("mekanism:fluorite_ore","mekanism:deepslate_fluorite_ore","minecraft:stone")) {
                var state=BuiltInRegistries.BLOCK.get(ResourceLocation.parse(block)).defaultBlockState();
                var drops=new net.neoforged.neoforge.event.level.BlockDropsEvent(serverLevel,new BlockPos(0,65,0),state,null,new ArrayList<>(),player,new ItemStack(net.minecraft.world.item.Items.DIAMOND_PICKAXE));
                drops.setDroppedExperience(9);net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(drops);
                if(drops.getDroppedExperience()!=(block.equals("minecraft:stone")?9:0))throw new IllegalStateException("XP restriction failed for "+block);
                hookChecks++;
            }
            var ledger=JsonParser.parseString(Files.readString(Path.of(System.getProperty("kubejs.portLedger")))).getAsJsonArray();
            List<String> missingRecipes=new ArrayList<>();int expected=0;
            for(var row:ledger) {
                var entry=row.getAsJsonObject();String method=entry.get("method").getAsString();
                if(!entry.get("status").getAsString().equals("ported")||method.equals("remove")||method.equals("replaceOutput"))continue;
                expected++;String id=entry.get("id").getAsString();
                if(event.getServer().getRecipeManager().byKey(ResourceLocation.parse(id)).isEmpty())missingRecipes.add(id);
            }
            if (Boolean.getBoolean("kubejs.finalRepairChecks")) {
                for (String id : List.of("createdeco:placard", "neoncraft:c_orange_crafting")) {
                    if (event.getServer().getRecipeManager().byKey(ResourceLocation.parse(id)).isEmpty())
                        throw new IllegalStateException("Permanent repaired recipe missing: " + id);
                }
                if (event.getServer().getRecipeManager().byKey(ResourceLocation.parse("nfm:beige_cup")).isPresent())
                    throw new IllegalStateException("Unsupported beige recipe was not disabled");
                System.out.println("KUBEJS_FINAL_REPAIR_CHECKS passed: two repaired recipes loaded; unsupported recipe absent");
            }
            var result=Map.of("expected_additions",expected,"missing_recipes",missingRecipes,"validated_loaded_additions",expected-missingRecipes.size(),"native_restriction_checks",hookChecks);
            Files.writeString(Path.of(System.getProperty("kubejs.portEvidence")),new GsonBuilder().setPrettyPrinting().create().toJson(result));
            System.out.println("KUBEJS_PORT_VALIDATION "+result);
            event.getServer().halt(false);
            return;
        }
        var helper=event.getServer().overworld();
        var set=MigrationManager.INSTANCE.current();if(set==null)throw new IllegalStateException("Migration set required");
        Path fixtures=Path.of(System.getProperty("inventory.fixtures"));
        var manifest=JsonParser.parseString(Files.readString(fixtures.resolve("manifest.json"))).getAsJsonArray();
        List<Map<String,Object>> issues=new ArrayList<>();Map<String,Integer> counts=new TreeMap<>();
        var stats=new MigrationStatistics();var encounters=new EncounterReporter(10);
        var lookup=FramedBlocksMigration.class.getDeclaredMethod("blockStateAt",CompoundTag.class,CompoundTag.class);lookup.setAccessible(true);
        for(var row:manifest) {
            var entry=row.getAsJsonObject();String location=entry.get("source").getAsString()+"#"+entry.get("record").getAsInt();CompoundTag chunk;
            try(var input=new DataInputStream(Files.newInputStream(fixtures.resolve(entry.get("fixture").getAsString())))){chunk=NbtIo.read(input,NbtAccounter.unlimitedHeap());}
            if(entry.get("kind").getAsString().equals("entities")) {
                var entities=StandaloneMigration.entities(chunk.getList("Entities",10));
                validateItems(entities,helper,location,issues,counts,"");increment(counts,"entity_fixture_records");continue;
            }
            chunk=(CompoundTag)DataFixers.getDataFixer().update(References.CHUNK,new Dynamic<>(NbtOps.INSTANCE,chunk),chunk.getInt("DataVersion"),SharedConstants.getCurrentVersion().getDataVersion().getVersion()).getValue();
            var outcome=ChunkMigration.migrateChunk(entry.get("dimension").getAsString(),chunk.getInt("xPos"),chunk.getInt("zPos"),chunk,set,stats,encounters,BlockStateTag.ofId("minecraft:barrier"),false);
            increment(counts,"terrain_fixture_records");
            if(outcome.aborted())issue(issues,"aborted_chunk",location,outcome.errors().toString());
            for(String warning:outcome.errors())issue(issues,"migration_warning",location,warning);
            validateItems(chunk,helper,location,issues,counts,"");
            for(Tag raw:chunk.getList("block_entities",10)) {
                CompoundTag saved=(CompoundTag)raw;Map<String,Long> before=stock(saved,"");
                // Camouflage item mirrors belong to block materials, not a container inventory.
                if(saved.getString("id").startsWith("framedblocks:")&&!saved.contains("Items")&&!saved.contains("Inventory")&&!saved.contains("inventory"))continue;
                if(before.isEmpty()&&!hasInventory(saved))continue;
                String where=location+" @ "+saved.getInt("x")+","+saved.getInt("y")+","+saved.getInt("z")+" "+saved.getString("id");
                increment(counts,"native_inventory_candidates");
                try {
                    BlockStateTag sourceState=(BlockStateTag)lookup.invoke(null,chunk,saved);
                    var block=BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(sourceState.id())).orElseThrow(()->new IllegalArgumentException("Block not registered"));
                    BlockState state=block.defaultBlockState();
                    for(var property:state.getProperties())if(sourceState.hasProperty(property.getName()))state=withProperty(state,property,sourceState.propertyValue(property.getName()));
                    BlockPos pos=new BlockPos(saved.getInt("x"),saved.getInt("y"),saved.getInt("z"));
                    var entity=BlockEntity.loadStatic(pos,state,saved.copy(),helper.registryAccess());
                    if(entity==null)throw new IllegalArgumentException("Native block entity failed to load");
                    entity.setLevel(helper);
                    CompoundTag encoded=entity.saveWithFullMetadata(helper.registryAccess());
                    Map<String,Long> after=stock(encoded,"");
                    if(!before.equals(after))issue(issues,"native_stock_difference",where,"Before="+before+" After="+after);
                    var restored=BlockEntity.loadStatic(pos,state,encoded.copy(),helper.registryAccess());
                    if(restored==null)throw new IllegalArgumentException("Native reload failed");
                    restored.setLevel(helper);
                    if(!after.equals(stock(restored.saveWithFullMetadata(helper.registryAccess()),"")))issue(issues,"native_restart_difference",where,"Saved stock changed on second load/save");
                    increment(counts,"native_load_save_completed");
                    if(saved.contains("blockmigrator:legacyFantasyInventory")&&before.equals(after))increment(counts,"fantasy_inventory_recovered");
                }catch(Exception error){issue(issues,"native_check_exception",where,error.toString());}
            }
            if((counts.get("terrain_fixture_records")%100)==0)System.out.println("INVENTORY_AUDIT_PROGRESS "+counts);
        }
        Map<String,Object> report=new LinkedHashMap<>();report.put("scope","All inventory-bearing source map chunks, converted in memory; actual target owner load/save/reload. No city world loaded or written.");report.put("counts",counts);report.put("issues",issues);report.put("status",issues.isEmpty()?"NATIVE_CHECKS_PASSED":"REVIEW_REQUIRED");
        Path evidence=Path.of(System.getProperty("inventory.evidence"));Files.createDirectories(evidence.getParent());Files.writeString(evidence,new GsonBuilder().setPrettyPrinting().create().toJson(report));event.getServer().halt(false);
    }
    private static boolean hasInventory(Tag t) {
        if(t instanceof CompoundTag c){for(String key:c.getAllKeys()){if(SavedPayloadClassification.archived(key))continue;if(Set.of("Items","Inventory","inventory").contains(key))return true;if(!key.equals("sections")&&hasInventory(c.get(key)))return true;}}
        else if(t instanceof ListTag l)for(Tag child:l)if(hasInventory(child))return true;return false;
    }
    private static Map<String,Long> stock(Tag tag,String field) {
        Map<String,Long> result=new TreeMap<>();
        if(tag instanceof CompoundTag c) {
            boolean item=SavedPayloadClassification.isItem(c,field)||(!c.contains("x")&&!c.contains("Pos")&&c.getString("id").contains(":")&&!c.contains("Count")&&!c.contains("count")&&(field.equals("coverStack")||field.matches("[0-9]+")));
            if(item){long count=c.contains("Count")?c.getLong("Count"):c.contains("count")?c.getLong("count"):1;if(count>0)result.merge(c.getString("id"),count,Long::sum);}
            for(String key:c.getAllKeys())if(!SavedPayloadClassification.archived(key)&&!Set.of("sections","StackForSale","TradeStack","BlockState","camo_stack","polymorph:block_entity_recipe_data").contains(key))stock(c.get(key),key).forEach((id,count)->result.merge(id,count,Long::sum));
        }else if(tag instanceof ListTag list)for(int i=0;i<list.size();i++)stock(list.get(i),Integer.toString(i)).forEach((id,count)->result.merge(id,count,Long::sum));
        return result;
    }
    private static void validateItems(Tag tag,net.minecraft.server.level.ServerLevel helper,String where,List<Map<String,Object>> issues,Map<String,Integer> counts,String field) {
        if(tag instanceof CompoundTag c) {
            if(SavedPayloadClassification.isItem(c,field)&&!EmptyItemStackMigration.empty(c)) {
                increment(counts,"item_payload_checks");String id=c.getString("id");var rl=ResourceLocation.tryParse(id);
                if(rl==null||!BuiltInRegistries.ITEM.containsKey(rl))issue(issues,"unregistered_item",where,id);
                else if(c.contains("count")&&ItemStack.parse(helper.registryAccess(),c).isEmpty())issue(issues,"invalid_native_item_components",where,id);
            }
            for(String key:c.getAllKeys())if(!SavedPayloadClassification.archived(key)&&!Set.of("sections","camo_stack").contains(key))validateItems(c.get(key),helper,where+"/"+key,issues,counts,key);
        }else if(tag instanceof ListTag list)for(int i=0;i<list.size();i++)validateItems(list.get(i),helper,where+"/"+i,issues,counts,Integer.toString(i));
    }
    @SuppressWarnings({"rawtypes","unchecked"}) private static BlockState withProperty(BlockState state,net.minecraft.world.level.block.state.properties.Property property,String value){return state.setValue(property,(Comparable)property.getValue(value).orElseThrow());}
    private static void increment(Map<String,Integer> counts,String name){counts.merge(name,1,Integer::sum);}
    private static void issue(List<Map<String,Object>> issues,String type,String location,String detail){issues.add(Map.of("type",type,"location",location,"detail",detail));}
}
