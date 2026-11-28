package com.ashley.blockmigrator.migration.compat;

import com.google.gson.*;
import java.nio.file.*;
import java.io.*;
import java.util.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class CreateRailwayMigrationTest {
    @TempDir Path world;
    @BeforeAll static void setup(){com.ashley.blockmigrator.TestSupport.ensureBootstrapped();}
    static CompoundTag fixture() {
        var root=new CompoundTag();var data=new CompoundTag();root.put("data",data);var dims=new ListTag();
        for(String id:List.of("minecraft:overworld","test:other")){var d=new CompoundTag();d.putString("Id",id);dims.add(d);}data.put("DimensionPalette",dims);
        var graphs=new ListTag();var graph=new CompoundTag();var points=new CompoundTag();var stations=new ListTag();var p=new CompoundTag();p.putUUID("Id",UUID.fromString("00000000-0000-0000-0000-000000000001"));
        var pos=new CompoundTag();pos.putInt("X",-42);pos.putInt("Y",70);pos.putInt("Z",333);p.put("TilePos",pos);p.putInt("TileDimension",1);p.putString("Name","Unchanged");stations.add(p);points.put("create:station",stations);graph.put("Points",points);graphs.add(graph);data.put("RailGraphs",graphs);data.putString("Trains","untouched sentinel");return root;
    }
    static CompoundTag point(CompoundTag r){return r.getCompound("data").getList("RailGraphs",10).getCompound(0).getCompound("Points").getList("create:station",10).getCompound(0);}
    Path save(CompoundTag tag)throws Exception {Files.createDirectories(world.resolve("data"));var path=world.resolve("data/create_tracks.dat");NbtIo.writeCompressed(tag,path);return path;}
    @Test void legacyNamesBecomeModernWithoutChangingOtherDataOrInput() {
        var old=fixture();var snapshot=old.copy();var result=CreateRailwayMigration.convert(old,new JsonArray());
        assertEquals(snapshot,old);assertArrayEquals(new int[]{-42,70,333},point(result.tag()).getIntArray("BlockEntityPos"));assertEquals(1,point(result.tag()).getInt("BlockEntityDimension"));
        var expected=old.copy();point(expected).putIntArray("BlockEntityPos",new int[]{-42,70,333});point(expected).putInt("BlockEntityDimension",1);assertEquals(expected,result.tag());
        assertEquals(result.tag(),CreateRailwayMigration.convert(result.tag(),new JsonArray()).tag());
    }
    @Test void explicitModernLinkAndOriginArePreservedWithoutVerifiedRecovery() {
        var old=fixture();point(old).putIntArray("BlockEntityPos",new int[]{0,0,0});point(old).putInt("BlockEntityDimension",0);assertEquals(old,CreateRailwayMigration.convert(old,new JsonArray()).tag());
        point(old).putIntArray("BlockEntityPos",new int[]{8,9,10});assertEquals(old,CreateRailwayMigration.convert(old,new JsonArray()).tag());
    }
    @Test void malformedLegacyPositionAndDimensionFailWithoutMutatingInput() {
        var old=fixture();point(old).putIntArray("TilePos",new int[]{1,2});var snapshot=old.copy();assertThrows(IllegalArgumentException.class,()->CreateRailwayMigration.convert(old,new JsonArray()));assertEquals(snapshot,old);
        var invalid=fixture();point(invalid).putInt("TileDimension",22);assertThrows(IllegalArgumentException.class,()->CreateRailwayMigration.convert(invalid,new JsonArray()));
    }
    @Test void actualSourceAndConvertedCityRecoverAllSixteenLinksAndPreserveEntireOtherPayload()throws Exception {
        JsonArray recovery;try(var input=CreateRailwayMigrationTest.class.getResourceAsStream("/compat/city-railway-links-v1.json")){recovery=JsonParser.parseReader(new InputStreamReader(input)).getAsJsonObject().getAsJsonArray("points");}
        // Keep the broken-conversion fixture stable after the rolling reference is repaired.
        String convertedFixture="run-train-door-tests/world/blockmigrator-railway-links-v1/before.dat";
        for(String path:List.of("../Server Files 1.18.2/world/data/create_tracks.dat",convertedFixture)) {
            var old=NbtIo.readCompressed(Path.of(path),NbtAccounter.unlimitedHeap());var snapshot=old.copy();var converted=CreateRailwayMigration.convert(old,recovery);
            assertEquals(16,converted.outcomes().values().stream().filter(s->s.equals("legacy_link_converted")||s.equals("verified_origin_link_recovered")).count());assertEquals(snapshot,old);
            // Removing just the two new/changed link fields must restore complete input equality.
            var stripped=converted.tag().copy();var before=old.getCompound("data").getList("RailGraphs",10);var after=stripped.getCompound("data").getList("RailGraphs",10);
            for(int i=0;i<before.size();i++)for(String type:List.of("create:station","create:observer")) {
                var a=before.getCompound(i).getCompound("Points").getList(type,10);var b=after.getCompound(i).getCompound("Points").getList(type,10);
                for(int j=0;j<a.size();j++)for(String key:List.of("BlockEntityPos","BlockEntityDimension"))if(a.getCompound(j).contains(key))b.getCompound(j).put(key,a.getCompound(j).get(key).copy());else b.getCompound(j).remove(key);
            }
            assertEquals(old,stripped);assertEquals(converted.tag(),CreateRailwayMigration.convert(converted.tag(),recovery).tag());
        }
    }
    @Test void completedJournalNeverOverwritesLaterEdits()throws Exception {
        var path=save(fixture());var before=Files.readAllBytes(path);assertEquals("COMMITTED",CreateRailwayStartup.run(world,true,0).get("state").getAsString());
        assertArrayEquals(before,Files.readAllBytes(world.resolve(CreateRailwayStartup.DIRECTORY+"/before.dat")));var edit=fixture();point(edit).putString("Name","Player edit");NbtIo.writeCompressed(edit,path);var bytes=Files.readAllBytes(path);
        CreateRailwayStartup.run(world,true,0);assertArrayEquals(bytes,Files.readAllBytes(path));
    }
    @Test void interruptedPrepareResumesAndDisabledCannotLoadPendingConversion()throws Exception {
        var path=save(fixture());var before=Files.readAllBytes(path);assertThrows(IOException.class,()->CreateRailwayStartup.run(world,true,1));assertArrayEquals(before,Files.readAllBytes(path));
        assertThrows(IOException.class,()->CreateRailwayStartup.run(world,false,0));assertEquals("COMMITTED",CreateRailwayStartup.run(world,true,0).get("state").getAsString());assertEquals(3,point(NbtIo.readCompressed(path,NbtAccounter.unlimitedHeap())).getIntArray("BlockEntityPos").length);
    }
    @Test void interruptionAfterReplacementResumesWithoutDoubleConversion()throws Exception {
        var path=save(fixture());assertThrows(IOException.class,()->CreateRailwayStartup.run(world,true,2));var converted=Files.readAllBytes(path);CreateRailwayStartup.run(world,true,0);assertArrayEquals(converted,Files.readAllBytes(path));
    }
    @Test void changedTargetAndCorruptBackupFailClosed()throws Exception {
        var path=save(fixture());assertThrows(IOException.class,()->CreateRailwayStartup.run(world,true,1));Files.write(path,new byte[]{42});assertThrows(IOException.class,()->CreateRailwayStartup.run(world,true,0));assertArrayEquals(new byte[]{42},Files.readAllBytes(path));
        NbtIo.writeCompressed(fixture(),path);Files.write(world.resolve(CreateRailwayStartup.DIRECTORY+"/before.dat"),new byte[]{44});assertThrows(IOException.class,()->CreateRailwayStartup.run(world,true,0));
    }
    @Test void disabledDoesNotChangeFreshWorld()throws Exception {var path=save(fixture());var before=Files.readAllBytes(path);CreateRailwayStartup.run(world,false,0);assertArrayEquals(before,Files.readAllBytes(path));assertFalse(Files.exists(world.resolve(CreateRailwayStartup.DIRECTORY)));}
    @Test void recoveryRequiresMatchingUuidEdgeDistanceAndDimensionAndNeverOverwritesMovedLink() {
        var root=fixture();var p=point(root);p.putIntArray("BlockEntityPos",new int[3]);p.putInt("BlockEntityDimension",0);p.putDouble("Position",4.5);
        var edges=new ListTag();for(int x:List.of(10,20)){var e=new CompoundTag();e.putInt("D",1);e.putIntArray("Pos",new int[]{x,70,100});edges.add(e);}p.put("Edge",edges);
        var rows=JsonParser.parseString("""
            [{"type":"create:station","id":"00000000-0000-0000-0000-000000000001","dimension":"test:other","position":[-42,70,333],"distance":4.5,
              "edge":[{"dimension":"test:other","position":[10,70,100]},{"dimension":"test:other","position":[20,70,100]}]}]
            """).getAsJsonArray();
        assertArrayEquals(new int[]{-42,70,333},point(CreateRailwayMigration.convert(root,rows).tag()).getIntArray("BlockEntityPos"));
        for(String change:List.of("uuid","edge","distance","dimension","moved")) {
            var edited=root.copy();var e=point(edited);
            switch(change){case "uuid"->e.putUUID("Id",UUID.randomUUID());case "edge"->e.getList("Edge",10).getCompound(0).putIntArray("Pos",new int[]{11,70,100});case "distance"->e.putDouble("Position",4.75);case "dimension"->e.getList("Edge",10).getCompound(0).putInt("D",0);case "moved"->e.putIntArray("BlockEntityPos",new int[]{1,2,3});}
            assertEquals(edited,CreateRailwayMigration.convert(edited,rows).tag(),change);
        }
    }
}
