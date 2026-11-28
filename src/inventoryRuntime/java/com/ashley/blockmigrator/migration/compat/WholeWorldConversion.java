package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.MigrationManager;
import com.ashley.blockmigrator.migration.*;
import com.ashley.blockmigrator.migration.compile.CompiledMigrationSet;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import com.google.gson.GsonBuilder;
import com.mojang.serialization.Dynamic;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.datafix.fixes.References;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.chunk.storage.*;

/** Opt-in offline record conversion in a guarded disposable copy, never a city ServerLevel. */
public final class WholeWorldConversion {
    private static final GsonBuilder JSON=new GsonBuilder().setPrettyPrinting();
    private static final Map<String,Integer> counts=new TreeMap<>();
    private static final List<Map<String,Object>> issues=new ArrayList<>();
    private static final List<String> successfulFiles=new ArrayList<>();
    private static void count(String key){counts.merge(key,1,Integer::sum);}
    private static void issue(String where,String reason){issues.add(Map.of("location",where,"reason",reason));}
    private static CompoundTag upgrade(CompoundTag tag,com.mojang.datafixers.DSL.TypeReference type) {
        return (CompoundTag)DataFixers.getDataFixer().update(type,new Dynamic<>(NbtOps.INSTANCE,tag.copy()),tag.getInt("DataVersion"),SharedConstants.getCurrentVersion().getDataVersion().getVersion()).getValue();
    }
    private static void items(Tag raw,String field,List<String> errors) {
        if(raw instanceof CompoundTag tag) {
            if(SavedPayloadClassification.isItem(tag,field)) {
                var id=ResourceLocation.tryParse(tag.getString("id"));
                if(id==null||!BuiltInRegistries.ITEM.containsKey(id))errors.add("Unregistered item "+tag.getString("id"));
            }
            for(String key:tag.getAllKeys())if(!SavedPayloadClassification.archived(key)&&!key.equals("sections"))items(tag.get(key),key,errors);
        } else if(raw instanceof ListTag list)for(Tag tag:list)items(tag,field,errors);
    }
    private static void entityTypes(ListTag entities,List<String> errors) {
        for(Tag raw:entities) {
            var tag=(CompoundTag)raw;var id=ResourceLocation.tryParse(tag.getString("id"));
            if(id==null||!BuiltInRegistries.ENTITY_TYPE.containsKey(id))errors.add("Unregistered entity "+tag.getString("id"));
            entityTypes(tag.getList("Passengers",Tag.TAG_COMPOUND),errors);
        }
    }
    @SuppressWarnings({"rawtypes","unchecked"})
    private static BlockState property(BlockState state,net.minecraft.world.level.block.state.properties.Property property,String value) {
        var parsed=property.getValue(value);if(parsed.isEmpty())throw new IllegalArgumentException("Invalid block property "+property.getName()+"="+value);
        return state.setValue(property,(Comparable)parsed.get());
    }
    private static void furnitureNative(CompoundTag chunk,MinecraftServer server,List<String> errors) {
        for(Tag raw:chunk.getList("block_entities",Tag.TAG_COMPOUND)) {
            var saved=(CompoundTag)raw;String id=saved.getString("id");
            boolean createTank=id.equals("create:fluid_tank")||id.equals("create:creative_fluid_tank");
            if(!id.startsWith("fantasyfurniture")&&!id.equals("supplementaries:jar")&&!createTank)continue;
            try {
                var stateTag=FramedBlocksMigration.blockStateAt(chunk,saved);
                var block=BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(stateTag.id())).orElseThrow();
                var state=block.defaultBlockState();
                for(var property:state.getProperties())if(stateTag.hasProperty(property.getName()))state=property(state,property,stateTag.propertyValue(property.getName()));
                var pos=new BlockPos(saved.getInt("x"),saved.getInt("y"),saved.getInt("z"));
                var nativeEntity=BlockEntity.loadStatic(pos,state,saved.copy(),server.registryAccess());
                if(nativeEntity==null)throw new IllegalArgumentException("Native entity failed to load");
                nativeEntity.setLevel(server.overworld());var encoded=nativeEntity.saveWithFullMetadata(server.registryAccess());
                if(createTank) {
                    var before=saved.getCompound("TankContent").getCompound("Fluid");
                    var after=encoded.getCompound("TankContent").getCompound("Fluid");
                    if(!before.equals(after))throw new IllegalArgumentException("Native Create tank fluid identity/amount/components changed: "+before+" -> "+after);
                    if(!before.isEmpty())count("create_tank_nonempty_native_checks");
                }
                for(String key:saved.getCompound("Components").getAllKeys()) {
                    if(!key.startsWith("fantasyfurniture:inventory")&&!key.equals("fantasyfurniture:furnace/smelting"))continue;
                    var before=saved.getCompound("Components").getCompound(key);var after=encoded.getCompound("Components").getCompound(key);
                    var beforeItems=before.getList("Items",Tag.TAG_COMPOUND);var afterItems=after.getList("Items",Tag.TAG_COMPOUND);
                    if(beforeItems.size()!=afterItems.size())throw new IllegalArgumentException("Native furniture inventory size changed");
                    for(int i=0;i<beforeItems.size();i++) {
                        var a=beforeItems.getCompound(i);var b=afterItems.getCompound(i);
                        var first=ItemStack.parseOptional(server.registryAccess(),a);var second=ItemStack.parseOptional(server.registryAccess(),b);
                        if(first.isEmpty()||second.isEmpty()||a.getInt("Slot")!=b.getInt("Slot")||first.getCount()!=second.getCount()||!ItemStack.isSameItemSameComponents(first,second))
                            throw new IllegalArgumentException("Native furniture item/components/slot changed");
                    }
                    if(key.equals("fantasyfurniture:furnace/smelting")) {
                        for(String field:List.of("BurnTime","CookTime","CookTimeTotal"))if(before.getInt(field)!=after.getInt(field))throw new IllegalArgumentException("Native furnace timer changed: "+field);
                        if(!before.getCompound("RecipesUsed").equals(after.getCompound("RecipesUsed")))throw new IllegalArgumentException("Native furnace recipe usage changed");
                    }
                }
                var reload=BlockEntity.loadStatic(pos,state,encoded.copy(),server.registryAccess());
                if(reload==null)throw new IllegalArgumentException("Native entity failed to reload");
                reload.setLevel(server.overworld());
                var second=reload.saveWithFullMetadata(server.registryAccess());
                if(!encoded.getCompound("Components").equals(second.getCompound("Components")))throw new IllegalArgumentException("Native components changed on second save");
                if(createTank&&!encoded.getCompound("TankContent").equals(second.getCompound("TankContent")))throw new IllegalArgumentException("Native Create tank fluid changed on reload");
                count(createTank?"create_tank_native_checks":id.equals("supplementaries:jar")?"jar_native_checks":"furniture_native_checks");
            }catch(Exception error){errors.add("Native check "+id+" @ "+saved.getInt("x")+","+saved.getInt("y")+","+saved.getInt("z")+": "+error);}
        }
    }
    private static void furnaceProgressChecks(MinecraftServer server,CompiledMigrationSet set) {
        for(String block:List.of("fantasyfurniture_nordic:oven","fantasyfurniture_venthyr:oven","fantasyfurniture_dunmer:oven")) {
            var tag=new CompoundTag();tag.putString("id",set.compatibility().entityByBlock().get(block));tag.putInt("x",0);tag.putInt("y",64);tag.putInt("z",0);
            var apex=new CompoundTag();var inventory=new CompoundTag();inventory.putInt("Size",3);var contents=new ListTag();
            for(String item:List.of("minecraft:iron_ore","minecraft:coal")) {
                var stack=new CompoundTag();stack.putString("id",item);stack.putByte("Count",(byte)7);stack.putByte("Slot",(byte)contents.size());contents.add(stack);
            }
            inventory.put("Items",contents);apex.put("Inventory",inventory);apex.putInt("BurnTime",80);apex.putInt("SmeltTime",23);apex.putInt("TotalSmeltTime",200);
            var recipes=new CompoundTag();recipes.putInt("minecraft:iron_ingot_from_smelting_iron_ore",4);apex.put("RecipesUsed",recipes);tag.put("ApexData",apex);
            FantasyFurnitureInventoryMigration.convert(tag,tag.getString("id"));
            var chunk=new CompoundTag();var entities=new ListTag();entities.add(tag);chunk.put("block_entities",entities);
            var section=new CompoundTag();section.putByte("Y",(byte)4);var states=new CompoundTag();var palette=new ListTag();var entry=new CompoundTag();entry.putString("Name",block);palette.add(entry);states.put("palette",palette);section.put("block_states",states);var sections=new ListTag();sections.add(section);chunk.put("sections",sections);
            var errors=new ArrayList<String>();furnitureNative(chunk,server,errors);
            if(!errors.isEmpty())throw new IllegalStateException("Positive furnace progress regression: "+errors);
            counts.compute("furniture_native_checks",(key,value)->value-1);
            count("positive_furnace_progress_checks");
        }
    }
    private static void garagePartChecks(MinecraftServer server,CompiledMigrationSet set) {
        for(String colour:List.of("white","silver","gray","black"))for(String facing:List.of("north","south","east","west"))for(String open:List.of("true","false"))for(String powered:List.of("true","false")) {
            String id="mcwdoors:garage_"+colour+"_door";
            var state=BlockStateTag.of(id,Map.of("part",StringTag.valueOf("bottom"),"facing",StringTag.valueOf(facing),"open",StringTag.valueOf(open),"powered",StringTag.valueOf(powered)));
            var next=GarageDoorStateMigration.migrate(state);
            if(open.equals("true")) {
                if(!next.id().equals("minecraft:air")||!next.properties().isEmpty())throw new IllegalStateException("Open legacy lower section was not removed");
            } else if(!next.id().equals(id)||!next.propertyValue("part").equals("middle")||!next.propertyValue("facing").equals(facing)||!next.propertyValue("open").equals(open)||!next.propertyValue("powered").equals(powered))throw new IllegalStateException("Closed garage properties changed beyond old bottom part");
            var decoded=NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(),next.toNbt());
            if(!NbtUtils.writeBlockState(decoded).equals(next.toNbt()))throw new IllegalStateException("Native garage decoder changed corrected state");
            if(!GarageDoorStateMigration.migrate(next).equals(next))throw new IllegalStateException("Corrected garage state is not idempotent");
            count("garage_bottom_native_state_checks");
        }
        // Three adjacent columns in the disposable helper world, never the copied city.
        var level=server.overworld();var id=ResourceLocation.parse("mcwdoors:garage_white_door");
        var block=BuiltInRegistries.BLOCK.get(id);var expected=new HashMap<BlockPos,BlockState>();
        for(int x=32;x<35;x++) {
            level.setBlock(new BlockPos(x,249,32),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),2);
            for(int y=250;y<=252;y++) {
                var tag=BlockStateTag.of(id.toString(),Map.of("part",StringTag.valueOf(y==251?"middle":"top"),"facing",StringTag.valueOf("north"),"open",StringTag.valueOf("false"),"powered",StringTag.valueOf("false")));
                var state=NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(),tag.toNbt());var pos=new BlockPos(x,y,32);
                level.setBlock(pos,state,2);expected.put(pos,y==250?NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(),GarageDoorStateMigration.migrate(BlockStateTag.of(id.toString(),Map.of("part",StringTag.valueOf("bottom"),"facing",StringTag.valueOf("north"),"open",StringTag.valueOf("false"),"powered",StringTag.valueOf("false")))).toNbt()):state);
            }
        }
        for(int repetition=0;repetition<2;repetition++)for(int x=32;x<35;x++)server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(),"execute in minecraft:overworld if block "+x+" 250 32 mcwdoors:garage_white_door[facing=north,open=false,part=top,powered=false] run setblock "+x+" 250 32 mcwdoors:garage_white_door[facing=north,open=false,part=middle,powered=false] replace");
        for(var entry:expected.entrySet())if(!level.getBlockState(entry.getKey()).equals(entry.getValue()))throw new IllegalStateException("Adjacent garage recovery modified an unintended state at "+entry.getKey());
        count("garage_adjacent_recovery_and_repeat_checks");
        garageOpeningChecks(server);
    }
    private static void garageOpeningChecks(MinecraftServer server) {
        var level=server.overworld();
        for(String colour:List.of("white","silver","gray","black"))for(String facing:List.of("north","south","east","west"))for(boolean initiallyOpen:List.of(false,true)) {
            var block=BuiltInRegistries.BLOCK.get(ResourceLocation.parse("mcwdoors:garage_"+colour+"_door"));
            try {
                var toggle=block.getClass().getDeclaredMethod("toggleDoor",Level.class,BlockPos.class,boolean.class,net.minecraft.core.Direction.class);
                toggle.setAccessible(true);
                var direction=net.minecraft.core.Direction.byName(facing);
                // Six adjacent four-high columns match the supplied screenshot. A separate door
                // beyond a one-block gap must not be altered by native open/close propagation.
                for(int x=64;x<=71;x++) {
                    level.setBlock(new BlockPos(x,249,64),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),2);
                    for(int y=250;y<=253;y++)level.setBlock(new BlockPos(x,y,64),net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),2);
                }
                BlockState neighbor=null;
                for(int x=64;x<=71;x++) {
                    if(x==70)continue;
                    for(int y=250;y<=253;y++) {
                        var old=BlockStateTag.of(BuiltInRegistries.BLOCK.getKey(block).toString(),Map.of("part",StringTag.valueOf(y==253?"top":y==250?"bottom":"middle"),"facing",StringTag.valueOf(facing),"open",StringTag.valueOf(Boolean.toString(initiallyOpen)),"powered",StringTag.valueOf("false")));
                        var state=NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(),GarageDoorStateMigration.migrate(old).toNbt());
                        level.setBlock(new BlockPos(x,y,64),state,2);
                        if(x==71&&y==253)neighbor=state;
                    }
                }
                var clicked=new BlockPos(66,253,64);
                // Invoke the real installed mod's interaction operation, not a simulated rebuild.
                for(boolean open:initiallyOpen?List.of(false,true,false):List.of(true,false)) {
                    toggle.invoke(block,level,clicked,open,direction);
                    for(int x=64;x<70;x++)for(int y=250;y<=253;y++) {
                        var state=level.getBlockState(new BlockPos(x,y,64));
                        if(open&&y<253) {if(!state.isAir())throw new IllegalStateException("Native opening retained a lower garage block");}
                        else {
                            var saved=NbtUtils.writeBlockState(state);var props=saved.getCompound("Properties");
                            if(state.getBlock()!=block||!props.getString("part").equals(y==253?"top":"middle")||!props.getString("open").equals(Boolean.toString(open))||!props.getString("facing").equals(facing))throw new IllegalStateException("Door failed single-click native open/close: "+saved);
                            if(!GarageDoorStateMigration.migrate(BlockStateTag.fromNbt(saved)).toNbt().equals(saved))throw new IllegalStateException("Reopened garage is not migration-idempotent");
                        }
                    }
                    if(!level.getBlockState(new BlockPos(71,253,64)).equals(neighbor))throw new IllegalStateException("Separate nearby garage was changed");
                }
                count("garage_native_open_close_scenarios");
            } catch(ReflectiveOperationException failure) {throw new IllegalStateException("Native garage interaction check failed",failure);}
        }
    }
    private static String dimension(Path relative) {
        if(relative.getName(0).toString().equals("DIM-1"))return "minecraft:the_nether";
        if(relative.getName(0).toString().equals("DIM1"))return "minecraft:the_end";
        if(relative.getName(0).toString().equals("dimensions")) {
            StringJoiner name=new StringJoiner("/");for(int i=2;i<relative.getNameCount()-2;i++)name.add(relative.getName(i).toString());
            return relative.getName(1)+":"+name;
        }
        return "minecraft:overworld";
    }
    private static void evidence(Path out,boolean finished)throws IOException {
        var report=new LinkedHashMap<String,Object>();report.put("finished",finished);report.put("counts",counts);report.put("issues",issues);
        report.put("successfully_processed_region_files",successfulFiles);
        report.put("scope","Serialized native-DFU + BlockMigrator conversion of existing terrain, entities and structure templates only; failed records retain their original serialized NBT. Playerdata and level metadata unchanged. No target city chunks generated or loaded into a ServerLevel.");
        report.put("deployment_ready",false);report.put("native_world_restart_verified",false);
        Files.writeString(out.resolve("conversion.json"),JSON.create().toJson(report));
    }
    public static void run(MinecraftServer server)throws Exception {
        Path world=Path.of(System.getProperty("wholeWorld.copy")).toRealPath();
        Path expected=Path.of("..").toAbsolutePath().normalize().resolve("outputs/whole-world-conversion-20261007/world").normalize();
        // Guard on both marker and exact dedicated output directory; no user path interpolation.
        if(!world.equals(expected)||!Files.isRegularFile(world.resolve("CONVERSION-NOT-DEPLOYABLE.txt")))throw new IllegalStateException("Disposable world guard failed: "+world+" expected "+expected);
        Path out=Path.of(System.getProperty("wholeWorld.evidence"));Files.createDirectories(out);
        var set=MigrationManager.INSTANCE.current();if(set==null)throw new IllegalStateException("Migration set absent");
        furnaceProgressChecks(server,set);
        var stats=new MigrationStatistics();var encounters=new EncounterReporter(20);
        var registry=new TreeMap<String,Object>();
        registry.put("blocks",BuiltInRegistries.BLOCK.keySet().stream().map(Object::toString).sorted().toList());
        registry.put("items",BuiltInRegistries.ITEM.keySet().stream().map(Object::toString).sorted().toList());
        registry.put("entities",BuiltInRegistries.ENTITY_TYPE.keySet().stream().map(Object::toString).sorted().toList());
        Files.writeString(out.resolve("runtime-registry.json"),JSON.create().toJson(registry));
        List<Path> regions;
        try(var paths=Files.walk(world)) {
            regions=paths.filter(p->p.toString().endsWith(".mca")&&Set.of("region","entities").contains(p.getParent().getFileName().toString())).sorted().toList();
        }
        for(Path file:regions) {
            if(Files.isSymbolicLink(file)||!file.toRealPath().startsWith(world))throw new IOException("Unsafe region path");
            String[] name=file.getFileName().toString().split("\\.");int rx=Integer.parseInt(name[1]),rz=Integer.parseInt(name[2]);
            String kind=file.getParent().getFileName().toString();Path relative=world.relativize(file);String dim=dimension(relative);
            var info=new RegionStorageInfo("isolated-conversion",Level.OVERWORLD,kind);
            try(var region=new RegionFile(info,file,file.getParent(),RegionFileVersion.VERSION_DEFLATE,false)) {
                for(int slot=0;slot<1024;slot++) {
                    ChunkPos pos=new ChunkPos(rx*32+slot%32,rz*32+slot/32);if(!region.hasChunk(pos))continue;
                    String where=relative+"#"+slot;count(kind+"_inspected");
                    CompoundTag original;
                    try(var input=region.getChunkDataInputStream(pos)) {
                        if(input==null)throw new IOException("Present record unreadable");original=NbtIo.read(input,NbtAccounter.unlimitedHeap());
                    }catch(Exception error){issue(where,error.toString());count(kind+"_retained");continue;}
                    try {
                        CompoundTag converted;List<String> errors=new ArrayList<>();
                        if(kind.equals("entities")) {
                            // Item conversion precedes DFU to retain legacy mod-owned payloads.
                            converted=original.copy();converted.put("Entities",StandaloneMigration.entities(original.getList("Entities",Tag.TAG_COMPOUND)));
                            converted=upgrade(converted,References.ENTITY_CHUNK);
                            entityTypes(converted.getList("Entities",Tag.TAG_COMPOUND),errors);
                        } else {
                            converted=upgrade(original,References.CHUNK);
                            var outcome=ChunkMigration.migrateChunk(dim,pos.x,pos.z,converted,set,stats,encounters,BlockStateTag.ofId("minecraft:barrier"),false);
                            if(outcome.aborted())errors.add("Chunk aborted: "+outcome.errors());
                            for(String warning:outcome.errors()) {
                                if(warning.contains("left unchanged")||warning.contains("requires")||warning.contains("unavailable"))errors.add(warning);
                                else issue(where,"Migration note: "+warning);
                            }
                            for(Tag section:converted.getList("sections",Tag.TAG_COMPOUND))for(Tag state:((CompoundTag)section).getCompound("block_states").getList("palette",Tag.TAG_COMPOUND)) {
                                String id=((CompoundTag)state).getString("Name");if(!set.isModern(id))errors.add("Unregistered block "+id);
                            }
                            for(Tag raw:converted.getList("block_entities",Tag.TAG_COMPOUND)) {
                                var entity=(CompoundTag)raw;
                                if(entity.getString("id").equals("DUMMY")) {
                                    // Vanilla protochunks save deferred factory placeholders under
                                    // this sentinel rather than a registered entity identifier.
                                    String block=FramedBlocksMigration.blockAt(converted,entity);
                                    var deferredBlock=ResourceLocation.tryParse(block);
                                    boolean deferredFactory=deferredBlock!=null&&BuiltInRegistries.BLOCK.getOptional(deferredBlock)
                                            .map(b->b.defaultBlockState().hasBlockEntity()).orElse(false);
                                    if(deferredFactory&&!set.compatibility().statelessBlocks().contains(block)) {
                                        entity.putBoolean("keepPacked",true);
                                        continue;
                                    }
                                    if(set.compatibility().statelessBlocks().contains(block)&&Set.of("id","x","y","z","keepPacked").containsAll(entity.getAllKeys())) {
                                        // A stale empty placeholder for a now-stateless block is
                                        // ignored by vanilla. Archive it before removing the sentinel.
                                        var archived=converted.getList("blockmigrator:legacyDeferredPlaceholders",Tag.TAG_COMPOUND);
                                        archived.add(entity.copy());converted.put("blockmigrator:legacyDeferredPlaceholders",archived);
                                        count("stale_deferred_placeholders_archived");continue;
                                    }
                                }
                                if(!set.compatibility().entityIds().contains(entity.getString("id")))errors.add("Unregistered block entity "+entity.getString("id")+" @ "+entity.getInt("x")+","+entity.getInt("y")+","+entity.getInt("z"));
                            }
                            var kept=new ListTag();
                            for(Tag raw:converted.getList("block_entities",Tag.TAG_COMPOUND)) {
                                var entity=(CompoundTag)raw;
                                boolean archived=entity.getString("id").equals("DUMMY")&&set.compatibility().statelessBlocks().contains(FramedBlocksMigration.blockAt(converted,entity))&&Set.of("id","x","y","z","keepPacked").containsAll(entity.getAllKeys());
                                if(!archived)kept.add(entity);
                            }
                            converted.put("block_entities",kept);
                        }
                        items(converted,"",errors);
                        if(kind.equals("region")&&errors.isEmpty())furnitureNative(converted,server,errors);
                        if(!errors.isEmpty()) {for(String error:new LinkedHashSet<>(errors))issue(where,error);count(kind+"_retained");continue;}
                        converted.putInt("DataVersion",SharedConstants.getCurrentVersion().getDataVersion().getVersion());
                        if(!converted.equals(original)) {
                            try(var output=region.getChunkDataOutputStream(pos)){NbtIo.write(converted,output);}
                            try(var input=region.getChunkDataInputStream(pos)) {
                                if(input==null||!converted.equals(NbtIo.read(input,NbtAccounter.unlimitedHeap())))throw new IOException("Write/reload verification failed");
                            }catch(Exception failure){try(var restore=region.getChunkDataOutputStream(pos)){NbtIo.write(original,restore);}throw failure;}
                            count(kind+"_converted");
                        } else count(kind+"_already_current");
                    }catch(Exception error){issue(where,error.toString());count(kind+"_retained");}
                }
            }
            successfulFiles.add(relative.toString());evidence(out,false);
            System.out.println("WHOLE_WORLD_PROGRESS "+counts+" file="+relative);
        }
        Path generated=world.resolve("generated");
        if(Files.isDirectory(generated))try(var paths=Files.walk(generated)) {
            for(Path file:paths.filter(p->p.toString().endsWith(".nbt")&&p.toString().contains("structures")).sorted().toList()) {
                count("templates_inspected");String where=world.relativize(file).toString();
                try {
                    var original=NbtIo.readCompressed(file,NbtAccounter.unlimitedHeap());
                    var converted=StructureTemplateMigration.convertStrict(upgrade(original,References.STRUCTURE),set);
                    converted.putInt("DataVersion",SharedConstants.getCurrentVersion().getDataVersion().getVersion());
                    if(!converted.equals(original)) {
                        Path temp=Files.createTempFile(file.getParent(),"converted-template-",".tmp");
                        try {
                            NbtIo.writeCompressed(converted,temp);
                            if(!converted.equals(NbtIo.readCompressed(temp,NbtAccounter.unlimitedHeap())))throw new IOException("Template reload verification failed");
                            Files.move(temp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                        }finally{Files.deleteIfExists(temp);}
                        count("templates_converted");
                    }else count("templates_already_current");
                }catch(Exception error){issue(where,error.toString());count("templates_retained");}
            }
        }
        garagePartChecks(server,set);
        evidence(out,true);System.out.println("WHOLE_WORLD_FINISHED "+counts);server.halt(false);
    }
}
