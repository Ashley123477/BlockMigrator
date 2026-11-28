package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.TestSupport;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FlashNpcStartupTest {
    @TempDir Path temporary;
    static FlashNpcBundle bundle;
    @BeforeAll static void init() throws Exception { TestSupport.ensureBootstrapped(); bundle=FlashNpcBundle.bundled(); }
    record Fixture(Path game,Path world,UUID neighbour,Map<Path,byte[]> neighbours) {}

    static Fixture fixture(Path base, int missing, boolean fullLevel) throws Exception {
        Path game=base.resolve("game"),world=game.resolve("world");Files.createDirectories(world.resolve("entities"));
        CompoundTag sample=FlashNpcBundle.source(bundle.npcs.values().iterator().next());
        byte[] uid=ByteBuffer.allocate(16).putLong(sample.getLong("WorldUUIDMost")).putLong(sample.getLong("WorldUUIDLeast")).array();
        assertEquals(bundle.manifest.get("worldUidSHA256").getAsString(),FlashNpcTransaction.hash(uid));Files.write(world.resolve("uid.dat"),uid);
        CompoundTag level=new CompoundTag(),data=new CompoundTag(),generation=new CompoundTag();
        Path helper=Path.of("run-npc-runtime-tests/world/level.dat");
        if(fullLevel && Files.exists(helper)) {level=NbtIo.readCompressed(helper,NbtAccounter.unlimitedHeap());data=level.getCompound("Data");generation=data.getCompound("WorldGenSettings");}
        generation.putLong("seed",bundle.manifest.get("worldSeed").getAsLong());data.put("WorldGenSettings",generation);level.put("Data",data);NbtIo.writeCompressed(level,world.resolve("level.dat"));
        Map<Path,FlashNpcRegion> regions=new LinkedHashMap<>();int absent=0;
        for(var entry:bundle.npcs.entrySet()) {
            if(absent++<missing)continue;
            var row=bundle.records.get(entry.getKey());Path path=world.resolve(row.get("sourceFile").getAsString().substring(6));
            FlashNpcRegion region=regions.get(path);if(region==null){Files.createDirectories(path.getParent());region=new FlashNpcRegion(path);regions.put(path,region);}
            int slot=row.get("slot").getAsInt();CompoundTag chunk=region.chunks.get(slot);
            if(chunk==null){chunk=new CompoundTag();chunk.putInt("DataVersion",2975);chunk.putIntArray("Position",new int[]{region.chunkX(slot),region.chunkZ(slot)});chunk.put("Entities",new ListTag());region.chunks.put(slot,chunk);}
            chunk.getList("Entities",10).add(FlashNpcBundle.source(entry.getValue()).copy());region.changes.put(slot,chunk);
        }
        UUID pig=UUID.randomUUID();FlashNpcRegion first=regions.values().iterator().next();var chunk=first.chunks.values().iterator().next();
        CompoundTag neighbour=new CompoundTag();neighbour.putString("id","minecraft:pig");neighbour.putUUID("UUID",pig);neighbour.putString("Sentinel","unrelated entity must be byte/field preserved");
        ListTag position=new ListTag();position.add(DoubleTag.valueOf(chunk.getIntArray("Position")[0]*16+8));position.add(DoubleTag.valueOf(70));position.add(DoubleTag.valueOf(chunk.getIntArray("Position")[1]*16+8));neighbour.put("Pos",position);chunk.getList("Entities",10).add(neighbour);
        for(var region:regions.values())for(var replacement:region.replacements().entrySet())Files.write(replacement.getKey(),replacement.getValue());
        Map<Path,byte[]> neighbours=new LinkedHashMap<>();
        Path existing=world.resolve("customnpcs/dialogs/Villager/1.json");Files.createDirectories(existing.getParent());Path nativeExisting=Path.of("run-npc-runtime-tests/world/customnpcs/dialogs/Villager/1.json");
        byte[] original=fullLevel && Files.exists(nativeExisting) ? Files.readAllBytes(nativeExisting) : "{DialogId:1,Title:\"Existing native dialogue\"}".getBytes();Files.write(existing,original);neighbours.put(existing,original);
        if(!fullLevel){Path factions=world.resolve("customnpcs/factions.dat");Files.write(factions,new byte[]{4,5,6});neighbours.put(factions,Files.readAllBytes(factions));}
        for(var entry:bundle.files.entrySet())if(entry.getKey().startsWith("quest-originals/")){
            Path path=game.resolve("config/ftbquests/quests/"+entry.getKey().substring(16));Files.createDirectories(path.getParent());Files.write(path,entry.getValue());
        }
        // Actual runtime uses the target pack's complete quest configuration. Source-only unit
        // fixtures retain all legacy quests to verify the merger preserves unrelated definitions.
        Path targetQuests=Path.of("../Server Files 1.21.1 LIVE/server-files/config/ftbquests/quests");
        if(fullLevel && Files.exists(targetQuests))try(var paths=Files.walk(targetQuests)) {
            for(Path source:paths.filter(Files::isRegularFile).toList()) {
                Path destination=game.resolve("config/ftbquests/quests").resolve(targetQuests.relativize(source));
                Files.createDirectories(destination.getParent());Files.copy(source,destination,StandardCopyOption.REPLACE_EXISTING);
            }
        }
        Path unrelated=game.resolve("config/ftbquests/quests/chapters/unrelated.snbt");Files.writeString(unrelated,"{id:\"F000000000000001\",quests:[{id:\"F000000000000002\",title:\"Keep this quest\"}]}\n");neighbours.put(unrelated,Files.readAllBytes(unrelated));
        return new Fixture(game,world,pig,neighbours);
    }
    static Map<UUID,CompoundTag> entities(Path world) throws Exception {
        Map<UUID,CompoundTag> result=new LinkedHashMap<>();try(var paths=Files.walk(world)){
            for(Path path:paths.filter(p->p.toString().endsWith(".mca")&&p.getParent().getFileName().toString().equals("entities")).toList()){
                for(var chunk:new FlashNpcRegion(path).chunks.values())for(Tag tag:chunk.getList("Entities",10)){
                    CompoundTag entity=(CompoundTag)tag;assertNull(result.put(entity.getUUID("UUID"),entity));
                }
            }
        }return result;
    }
    static Map<Path,String> entityHashes(Path world)throws Exception {
        Map<Path,String> result=new HashMap<>();try(var paths=Files.walk(world)){for(Path path:paths.filter(p->p.toString().endsWith(".mca")).toList())result.put(path,FlashNpcTransaction.hash(path));}return result;
    }
    static void edit(Fixture fixture,UUID uuid,java.util.function.Consumer<CompoundTag> change)throws Exception {
        var row=bundle.records.get(uuid);Path path=fixture.world.resolve(row.get("sourceFile").getAsString().substring(6));FlashNpcRegion region=new FlashNpcRegion(path);int slot=row.get("slot").getAsInt();
        for(Tag tag:region.chunks.get(slot).getList("Entities",10))if(((CompoundTag)tag).getUUID("UUID").equals(uuid))change.accept((CompoundTag)tag);
        region.changes.put(slot,region.chunks.get(slot));for(var entry:region.replacements().entrySet())Files.write(entry.getKey(),entry.getValue());
    }

    @Test void all126ConvertAndMissingRecoverWhileNeighboursAndOtherQuestsStayIntact()throws Exception {
        Fixture f=fixture(temporary,5,false);var originalEntities=entities(f.world);int originalQuests=0;
        for(var entry:bundle.files.entrySet())if(entry.getKey().startsWith("quest-originals/chapters/"))originalQuests+=FlashNpcQuestMerge.parse(entry.getValue()).getList("quests",10).size();
        var result=FlashNpcStartup.run(f.world,f.game,bundle,true,()->{});
        assertEquals(121,result.converted());assertEquals(5,result.recovered());assertEquals("COMMITTED",result.state());
        Map<UUID,CompoundTag> migrated=entities(f.world);assertEquals(127,migrated.size());assertEquals(originalEntities.get(f.neighbour),migrated.get(f.neighbour));
        for(var entry:bundle.npcs.entrySet())assertEquals(entry.getValue(),migrated.get(entry.getKey()));
        for(var entry:f.neighbours.entrySet())assertArrayEquals(entry.getValue(),Files.readAllBytes(entry.getKey()));
        int retained=0;for(var entry:bundle.files.entrySet())if(entry.getKey().startsWith("quests/chapters/"))retained+=FlashNpcQuestMerge.parse(Files.readAllBytes(f.game.resolve("config/ftbquests/"+entry.getKey()))).getList("quests",10).size();
        assertEquals(originalQuests,retained);assertFalse(Files.exists(f.world.resolve(FlashNpcTransaction.PENDING)));
        Map<Path,String> hashes=entityHashes(f.world);var again=FlashNpcStartup.run(f.world,f.game,bundle,true,()->{});assertEquals("ALREADY_COMMITTED",again.state());assertEquals(0,again.changedFiles());assertEquals(hashes,entityHashes(f.world));
    }
    @Test void interruptionResumesWithVerifiedBackupsBeforeReturning()throws Exception {
        Fixture f=fixture(temporary,4,false);assertThrows(IOException.class,()->FlashNpcStartup.run(f.world,f.game,bundle,true,()->{},3));
        FlashNpcTransaction tx=new FlashNpcTransaction(f.world,f.game);assertEquals("PREPARED",tx.readJournal().get("state").getAsString());assertTrue(Files.exists(f.world.resolve(FlashNpcTransaction.PENDING)));
        var result=FlashNpcStartup.run(f.world,f.game,bundle,true,()->{});assertEquals("RESUMED",result.state());assertEquals(127,entities(f.world).size());assertEquals("COMMITTED",tx.readJournal().get("state").getAsString());
    }
    @Test void corruptRecoveryOrChangedTargetStopsResumeWithoutFurtherWrites()throws Exception {
        Fixture f=fixture(temporary,0,false);assertThrows(IOException.class,()->FlashNpcStartup.run(f.world,f.game,bundle,true,()->{},1));
        FlashNpcTransaction tx=new FlashNpcTransaction(f.world,f.game);var row=tx.readJournal().getAsJsonArray("operations").get(0).getAsJsonObject();Files.writeString(tx.control.resolve(row.get("stage").getAsString()),"corrupt");
        Map<Path,String> before=entityHashes(f.world);assertThrows(IOException.class,()->FlashNpcStartup.run(f.world,f.game,bundle,true,()->{}));assertEquals(before,entityHashes(f.world));assertTrue(Files.exists(f.world.resolve(FlashNpcTransaction.PENDING)));
    }
    @Test void rollbackRestoresByteExactInputsAndRemovesCreatedResources()throws Exception {
        Fixture f=fixture(temporary,0,false);Map<Path,String> before=entityHashes(f.world);assertThrows(IOException.class,()->FlashNpcStartup.run(f.world,f.game,bundle,true,()->{},20));
        FlashNpcTransaction tx=new FlashNpcTransaction(f.world,f.game);tx.process(true,0);assertEquals(before,entityHashes(f.world));assertEquals("ROLLED_BACK",tx.readJournal().get("state").getAsString());assertThrows(IOException.class,()->FlashNpcStartup.run(f.world,f.game,bundle,true,()->{}));
    }
    @Test void minecraftEmptyRegionFilesArePreservedAndCanReceiveRecoveredEntities()throws Exception {
        Path path=temporary.resolve("r.0.0.mca");Files.write(path,new byte[0]);FlashNpcRegion region=new FlashNpcRegion(path);
        assertEquals(0,region.original.length);assertTrue(region.chunks.isEmpty());assertTrue(region.replacements().isEmpty());
        CompoundTag chunk=new CompoundTag();chunk.putIntArray("Position",new int[]{0,0});chunk.putInt("DataVersion",3955);ListTag list=new ListTag();list.add(bundle.npcs.values().iterator().next().copy());chunk.put("Entities",list);
        region.changes.put(0,chunk);Files.write(path,region.replacements().get(path));assertEquals(chunk,new FlashNpcRegion(path).chunks.get(0));
        Files.write(path,new byte[4096]);assertTrue(new FlashNpcRegion(path).chunks.isEmpty());
        byte[] corrupt=new byte[4096];corrupt[0]=1;Files.write(path,corrupt);assertThrows(IOException.class,()->new FlashNpcRegion(path));
    }
    @Test void completeUnpaddedFinalRecordLoadsButTruncatedPayloadDoesNot()throws Exception {
        Path path=temporary.resolve("r.0.0.mca");FlashNpcRegion region=new FlashNpcRegion(path);
        CompoundTag chunk=new CompoundTag();chunk.putIntArray("Position",new int[]{0,0});chunk.putInt("DataVersion",3955);chunk.put("Entities",new ListTag());region.changes.put(0,chunk);
        byte[] padded=region.replacements().get(path);int location=ByteBuffer.wrap(padded).getInt(0),start=(location>>>8)*4096,length=ByteBuffer.wrap(padded).getInt(start);
        byte[] unpadded=Arrays.copyOf(padded,start+4+length);Files.write(path,unpadded);
        FlashNpcRegion read=new FlashNpcRegion(path);assertEquals(chunk,read.chunks.get(0));assertArrayEquals(unpadded,read.original);assertTrue(read.replacements().isEmpty());
        Files.write(path,Arrays.copyOf(unpadded,unpadded.length-1));assertThrows(IOException.class,()->new FlashNpcRegion(path));
        // The allocation must still be large enough for the declared payload.
        ByteBuffer.wrap(padded).putInt(start,4093);Files.write(path,padded);assertThrows(IOException.class,()->new FlashNpcRegion(path));
    }
    @Test void fullOriginalEntityRegionsConvertAllNpcsAndPreserveAllOtherEntities()throws Exception {
        Path source=Path.of("../Server Files 1.18.2/world");Assumptions.assumeTrue(Files.isDirectory(source));Fixture f=fixture(temporary,0,false);
        int files=0;try(var paths=Files.walk(source)) {
            for(Path p:paths.filter(Files::isRegularFile).filter(p->p.getParent().getFileName().toString().equals("entities")&&(p.toString().endsWith(".mca")||p.toString().endsWith(".mcc"))).toList()) {
                Path destination=f.world.resolve(source.relativize(p));Files.createDirectories(destination.getParent());Files.copy(p,destination,StandardCopyOption.REPLACE_EXISTING);files++;
            }
        }
        assertEquals(56,files);Map<Path,String> beforeHashes=entityHashes(f.world);Map<UUID,CompoundTag> beforeEntities=entities(f.world);
        var result=FlashNpcStartup.run(f.world,f.game,bundle,true,()->{});assertEquals(126,result.converted());assertEquals(0,result.recovered());
        Map<UUID,CompoundTag> afterEntities=entities(f.world);assertEquals(beforeEntities.size(),afterEntities.size());
        for(var entry:beforeEntities.entrySet())if(!bundle.npcs.containsKey(entry.getKey()))assertEquals(entry.getValue(),afterEntities.get(entry.getKey()));
        Set<Path> changed=new HashSet<>();for(var row:bundle.records.values())changed.add(f.world.resolve(row.get("sourceFile").getAsString().substring(6)));
        Map<Path,String> afterHashes=entityHashes(f.world);for(var entry:beforeHashes.entrySet())if(!changed.contains(entry.getKey()))assertEquals(entry.getValue(),afterHashes.get(entry.getKey()));
        assertEquals("ALREADY_COMMITTED",FlashNpcStartup.run(f.world,f.game,bundle,true,()->{}).state());
    }
    @Test void interruptedRollbackCompletesBeforeLevelLoad()throws Exception {
        Fixture f=fixture(temporary,0,false);Map<Path,String> before=entityHashes(f.world);
        assertThrows(IOException.class,()->FlashNpcStartup.run(f.world,f.game,bundle,true,()->{},20));
        FlashNpcTransaction tx=new FlashNpcTransaction(f.world,f.game);
        assertThrows(IOException.class,()->tx.process(true,1));assertEquals("ROLLING_BACK",tx.readJournal().get("state").getAsString());
        assertThrows(IOException.class,()->FlashNpcStartup.run(f.world,f.game,bundle,false,()->{throw new IOException("Unavailable optional mods");}));
        assertEquals("ROLLED_BACK",tx.readJournal().get("state").getAsString());assertEquals(before,entityHashes(f.world));assertFalse(Files.exists(f.world.resolve(FlashNpcTransaction.PENDING)));
    }
    @Test void newDialogueCollisionDuringInterruptionPreventsCommit()throws Exception {
        Fixture f=fixture(temporary,0,false);assertThrows(IOException.class,()->FlashNpcStartup.run(f.world,f.game,bundle,true,()->{},1));
        Path collision=f.world.resolve("customnpcs/dialogs/Other/10000.json");Files.createDirectories(collision.getParent());Files.writeString(collision,"unrelated collision introduced while stopped");
        assertThrows(IOException.class,()->FlashNpcStartup.run(f.world,f.game,bundle,true,()->{}));
        assertEquals("PREPARED",new FlashNpcTransaction(f.world,f.game).readJournal().get("state").getAsString());assertTrue(Files.exists(f.world.resolve(FlashNpcTransaction.PENDING)));
    }
    @Test void queuedCleanupCannotDeleteNpcRegionsAfterConversion()throws Exception {
        Fixture f=fixture(temporary,0,false);UUID uuid=bundle.npcs.keySet().iterator().next();var row=bundle.records.get(uuid);
        Path original=f.world.resolve(row.get("sourceFile").getAsString().substring(6));FlashNpcRegion old=new FlashNpcRegion(original);int slot=row.get("slot").getAsInt();
        old.chunks.get(slot).getList("Entities",10).removeIf(tag->((CompoundTag)tag).getUUID("UUID").equals(uuid));old.changes.put(slot,old.chunks.get(slot));
        for(var entry:old.replacements().entrySet())Files.write(entry.getKey(),entry.getValue());
        Path outside=f.world.resolve("entities/r.3.0.mca");FlashNpcRegion region=new FlashNpcRegion(outside);CompoundTag chunk=new CompoundTag();
        chunk.putIntArray("Position",new int[]{96,0});chunk.putInt("DataVersion",3955);ListTag list=new ListTag();list.add(bundle.npcs.get(uuid).copy());chunk.put("Entities",list);region.changes.put(0,chunk);
        for(var entry:region.replacements().entrySet())Files.write(entry.getKey(),entry.getValue());Map<Path,String> before=entityHashes(f.world);
        com.ashley.blockmigrator.cleanup.CityCleanup.preview(f.world);com.ashley.blockmigrator.cleanup.CityCleanup.queue(f.world);
        assertThrows(IOException.class,()->FlashNpcStartup.run(f.world,f.game,bundle,true,()->{}));assertEquals(before,entityHashes(f.world));
        assertFalse(Files.exists(f.world.resolve(FlashNpcTransaction.DIRECTORY+"/journal.json")));
    }
    @Test void nativeDialogueCollisionDoesNotTouchEntityData()throws Exception {
        Fixture f=fixture(temporary,0,false);Path collision=f.world.resolve("customnpcs/dialogs/Other/10000.json");Files.createDirectories(collision.getParent());Files.writeString(collision,"existing unrelated record");
        Map<Path,String> before=entityHashes(f.world);assertThrows(IOException.class,()->FlashNpcStartup.run(f.world,f.game,bundle,true,()->{}));assertEquals(before,entityHashes(f.world));assertFalse(Files.exists(f.world.resolve(FlashNpcTransaction.DIRECTORY+"/journal.json")));
    }
    @Test void changedSourceAndUuidCollisionsArePreserved()throws Exception {
        Fixture f=fixture(temporary,0,false);UUID uuid=bundle.npcs.keySet().iterator().next();edit(f,uuid,t->t.putFloat("Health",19));Map<Path,String> before=entityHashes(f.world);
        assertThrows(IOException.class,()->FlashNpcStartup.run(f.world,f.game,bundle,true,()->{}));assertEquals(before,entityHashes(f.world));
        edit(f,uuid,t->{t.putFloat("Health",20);t.putString("id","minecraft:pig");});before=entityHashes(f.world);assertThrows(IOException.class,()->FlashNpcStartup.run(f.world,f.game,bundle,true,()->{}));assertEquals(before,entityHashes(f.world));
    }
    @Test void prerequisitesAndDisabledMigrationFailBeforeEntityWrites()throws Exception {
        Fixture f=fixture(temporary,0,false);Map<Path,String> before=entityHashes(f.world);
        assertThrows(IOException.class,()->FlashNpcStartup.run(f.world,f.game,bundle,true,()->{throw new IOException("missing permanent support");}));assertEquals(before,entityHashes(f.world));
        assertThrows(IOException.class,()->FlashNpcStartup.run(f.world,f.game,bundle,false,()->{}));assertEquals(before,entityHashes(f.world));
    }
    @Test void unrelatedWorldGetsNoNpcOrControlFiles()throws Exception {
        Path game=temporary.resolve("game"),world=game.resolve("world");Files.createDirectories(world);
        assertEquals("UNRELATED_WORLD",FlashNpcStartup.run(world,game,bundle,true,()->{fail("prerequisites must not run");}).state());assertEquals(0,Files.list(world).count());
    }
    @Test void completedTransactionNeverResurrectsLaterDeaths()throws Exception {
        Fixture f=fixture(temporary,0,false);FlashNpcStartup.run(f.world,f.game,bundle,true,()->{});UUID uuid=bundle.npcs.keySet().iterator().next();
        var row=bundle.records.get(uuid);Path path=f.world.resolve(row.get("sourceFile").getAsString().substring(6));FlashNpcRegion region=new FlashNpcRegion(path);int slot=row.get("slot").getAsInt();region.chunks.get(slot).getList("Entities",10).removeIf(t->((CompoundTag)t).getUUID("UUID").equals(uuid));region.changes.put(slot,region.chunks.get(slot));Files.write(path,region.replacements().get(path));
        var result=FlashNpcStartup.run(f.world,f.game,bundle,true,()->{});assertEquals("ALREADY_COMMITTED",result.state());assertFalse(entities(f.world).containsKey(uuid));
    }
    @Test void questThreeWayMergePreservesAdminTitleAndUnrelatedEntries()throws Exception {
        CompoundTag old=FlashNpcQuestMerge.parse("{id:\"A000000000000001\",title:\"old\",icon:\"legacy:item\"}".getBytes());CompoundTag target=old.copy();target.remove("icon");CompoundTag current=old.copy();current.putString("title","admin title");
        CompoundTag result=(CompoundTag)FlashNpcQuestMerge.merge(old,target,current,"quest");assertEquals("admin title",result.getString("title"));assertFalse(result.contains("icon"));
    }
    @Test void currentServerQuestReferencePreflightsWithoutLosingDefinitions()throws Exception {
        Path reference=Path.of("../Server Files 1.21.1 LIVE/server-files/config/ftbquests/quests");
        Assumptions.assumeTrue(Files.isDirectory(reference));Path game=temporary.resolve("game");Files.createDirectories(game);Path copy=game.resolve("config/ftbquests/quests");
        try(var files=Files.walk(reference)){for(Path file:files.filter(Files::isRegularFile).toList()){Path target=copy.resolve(reference.relativize(file));Files.createDirectories(target.getParent());Files.copy(file,target);}}
        Map<Path,byte[]> replacements=new LinkedHashMap<>(),observed=new LinkedHashMap<>();FlashNpcQuestMerge.plan(bundle,game,replacements,observed);
        for(var entry:replacements.entrySet()){
            CompoundTag before=FlashNpcQuestMerge.parse(Files.readAllBytes(entry.getKey())),after=FlashNpcQuestMerge.parse(entry.getValue());
            if(before.contains("quests",9))assertEquals(before.getList("quests",10).size(),after.getList("quests",10).size());
        }
    }
    @Test void retainPreparedFixtureForActualPreLevelRuntimeResume()throws Exception {
        Path fixtureRoot=Path.of("build/npc-startup-interrupted-fixture").toAbsolutePath();
        assertTrue(fixtureRoot.startsWith(Path.of("build").toAbsolutePath().normalize()));
        if(Files.exists(fixtureRoot)){FlashNpcTransaction.root(fixtureRoot);try(var paths=Files.walk(fixtureRoot)){for(Path p:paths.sorted(Comparator.reverseOrder()).toList())Files.delete(p);}}
        Fixture f=fixture(fixtureRoot,7,true);assertThrows(IOException.class,()->FlashNpcStartup.run(f.world,f.game,bundle,true,()->{},3));
        assertEquals("PREPARED",new FlashNpcTransaction(f.world,f.game).readJournal().get("state").getAsString());
    }
}
