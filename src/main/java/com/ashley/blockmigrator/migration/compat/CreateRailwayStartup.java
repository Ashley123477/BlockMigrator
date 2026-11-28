package com.ashley.blockmigrator.migration.compat;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

/** One-file, durable repair before Create reads create_tracks.dat. Originals are never modified in tests. */
public final class CreateRailwayStartup {
    public static final String DIRECTORY="blockmigrator-railway-links-v1";
    private static final String TARGET="data/create_tracks.dat";
    private CreateRailwayStartup() {}
    public static void beforeLevelLoad(MinecraftServer server)throws IOException {
        run(server.getWorldPath(LevelResource.ROOT),com.ashley.blockmigrator.Config.ENABLED.get(),0);
    }
    public static JsonObject run(Path world,boolean enabled,int failAfter)throws IOException {
        world=GeometryTransaction.root(world);
        Path target=GeometryTransaction.safe(world,TARGET),control=GeometryTransaction.safe(world,DIRECTORY),journal=control.resolve("journal.json");
        var observed=new LinkedHashMap<Path,byte[]>();
        boolean city=FlashNpcStartup.identity(world,FlashNpcBundle.bundled(),observed);
        if(Files.exists(journal)) {
            var j=JsonParser.parseString(new String(GeometryTransaction.readSafe(journal),StandardCharsets.UTF_8)).getAsJsonObject();
            validate(j,city);
            if(j.get("state").getAsString().equals("COMMITTED"))return j;
            if(!enabled)throw new IOException("Interrupted railway repair requires BlockMigrator enabled before Create can load");
            return commit(target,control,j,failAfter);
        }
        if(!enabled||!Files.exists(target))return new JsonObject();
        byte[] original=GeometryTransaction.readSafe(target);
        var tag=NbtIo.readCompressed(new ByteArrayInputStream(original),NbtAccounter.create(128L*1024*1024));
        if(!tag.getCompound("data").contains("RailGraphs",9))return new JsonObject();
        JsonArray recovery=new JsonArray();
        if(city)try(var input=CreateRailwayStartup.class.getResourceAsStream("/compat/city-railway-links-v1.json")) {
            if(input==null)throw new IOException("Missing verified railway recovery inventory");
            recovery=JsonParser.parseReader(new InputStreamReader(input,StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("points");
        }
        var result=CreateRailwayMigration.convert(tag,recovery);
        if(tag.equals(result.tag()))return new JsonObject();
        var buffer=new ByteArrayOutputStream();NbtIo.writeCompressed(result.tag(),buffer);byte[] next=buffer.toByteArray();
        if(!NbtIo.readCompressed(new ByteArrayInputStream(next),NbtAccounter.create(128L*1024*1024)).equals(result.tag()))throw new IOException("Railway stage failed round-trip validation");
        Files.createDirectories(control);
        if(Files.exists(control.resolve("before.dat"))||Files.exists(control.resolve("after.dat")))throw new IOException("Orphan railway recovery files; preserve and inspect before startup");
        GeometryTransaction.atomic(control.resolve("before.dat"),original);GeometryTransaction.atomic(control.resolve("after.dat"),next);
        if(!GeometryTransaction.hash(original).equals(GeometryTransaction.hash(control.resolve("before.dat")))||!GeometryTransaction.hash(next).equals(GeometryTransaction.hash(control.resolve("after.dat"))))throw new IOException("Railway recovery file hash mismatch");
        if(!GeometryTransaction.hash(original).equals(GeometryTransaction.hash(target)))throw new IOException("Railway data changed during preflight");
        for(var entry:observed.entrySet())if(!GeometryTransaction.hash(entry.getValue()).equals(GeometryTransaction.hash(entry.getKey())))throw new IOException("World identity changed during railway preflight");
        var j=new JsonObject();j.addProperty("format",1);j.addProperty("target",TARGET);j.addProperty("cityIdentityVerified",city);
        j.addProperty("before",GeometryTransaction.hash(original));j.addProperty("after",GeometryTransaction.hash(next));j.addProperty("state","PREPARED");
        j.add("links",GeometryTransaction.JSON.toJsonTree(result.outcomes()));write(control,j);
        if(failAfter==1)throw new IOException("Injected railway interruption after prepare");
        return commit(target,control,j,failAfter);
    }
    private static void validate(JsonObject j,boolean city)throws IOException {
        if(j.get("format").getAsInt()!=1||!TARGET.equals(j.get("target").getAsString())||j.get("cityIdentityVerified").getAsBoolean()!=city)throw new IOException("Railway journal identity/format mismatch");
        if(!Set.of("PREPARED","COMMITTED").contains(j.get("state").getAsString()))throw new IOException("Unknown railway journal state");
    }
    private static JsonObject commit(Path target,Path control,JsonObject j,int failAfter)throws IOException {
        for(String name:List.of("before","after"))if(!j.get(name).getAsString().equals(GeometryTransaction.hash(control.resolve(name+".dat"))))throw new IOException("Damaged railway "+name+" recovery data");
        String current=GeometryTransaction.hash(target),before=j.get("before").getAsString(),after=j.get("after").getAsString();
        if(!Objects.equals(current,before)&&!Objects.equals(current,after))throw new IOException("Railway file changed during interrupted repair; preserved without overwrite");
        if(Objects.equals(current,before))GeometryTransaction.atomic(target,GeometryTransaction.readSafe(control.resolve("after.dat")));
        if(failAfter==2)throw new IOException("Injected railway interruption after replacement");
        if(!after.equals(GeometryTransaction.hash(target)))throw new IOException("Railway commit verification failed");
        j.addProperty("state","COMMITTED");write(control,j);
        com.ashley.blockmigrator.BlockMigrator.LOGGER.info("[BlockMigrator] Create station/observer links repaired before load; verified backup: {}",control.resolve("before.dat"));
        return j;
    }
    private static void write(Path control,JsonObject j)throws IOException {GeometryTransaction.atomic(control.resolve("journal.json"),GeometryTransaction.JSON.toJson(j).getBytes(StandardCharsets.UTF_8));}
}
