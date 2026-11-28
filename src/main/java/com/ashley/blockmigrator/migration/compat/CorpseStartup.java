package com.ashley.blockmigrator.migration.compat;

import com.google.gson.JsonObject;
import com.ashley.blockmigrator.BlockMigrator;
import com.ashley.blockmigrator.Config;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** One-time city entity cleanup before Minecraft opens any dimension storage. */
public final class CorpseStartup {
    public static final String DIRECTORY="blockmigrator-corpse-cleanup-v1",PENDING=".corpse-cleanup-pending";
    private static final String BUNDLE="city-corpse-cleanup-v1",CORPSE="corpse:corpse";
    private CorpseStartup() {}
    public static void beforeLevelLoad(MinecraftServer server)throws IOException {
        JsonObject result=run(server.getWorldPath(LevelResource.ROOT),net.neoforged.fml.loading.FMLPaths.GAMEDIR.get(),
                Config.ENABLED.get()&&Config.FIRST_LAUNCH_CORPSE_CLEANUP.get());
        if(!result.isEmpty())BlockMigrator.LOGGER.info("[BlockMigrator] First-launch corpse cleanup {}: {} saved corpses; journal {}",
                result.get("state").getAsString(),removedCount(result),DIRECTORY+"/journal.json");
    }
    private static long removedCount(JsonObject journal) {
        if(journal.has("removedCorpseCount"))return journal.get("removedCorpseCount").getAsLong();
        // PREPARED is durable before optional report metadata; interruption there
        // must remain resumable, with the count recoverable from durable outcomes.
        return journal.getAsJsonObject("blocks").entrySet().stream()
                .mapToLong(entry->Long.parseLong(entry.getValue().getAsString().substring("removed=".length()))).sum();
    }
    static JsonObject run(Path world,Path game,boolean enabled)throws IOException {
        var txn=new GeometryTransaction(world,game,DIRECTORY,PENDING,"Saved corpse:corpse entities only; all other entities and world/player data preserved","entities");
        world=txn.world;
        var bundle=FlashNpcBundle.bundled();var observed=new LinkedHashMap<Path,byte[]>();
        if(bundle.manifest.has("protectedOriginalWorld")&&world.equals(Path.of(bundle.manifest.get("protectedOriginalWorld").getAsString()).toAbsolutePath().normalize()))
            throw new IOException("Original source world is protected; use a working copy for first launch");
        if(!FlashNpcStartup.identity(world,bundle,observed)) {
            if(Files.exists(txn.journal)||Files.exists(world.resolve(PENDING)))throw new IOException("Corpse cleanup world identity changed");
            return new JsonObject();
        }
        if(Files.exists(txn.journal)) {
            JsonObject journal=txn.readJournal();
            if(!BUNDLE.equals(journal.get("bundleId").getAsString()))throw new IOException("Unexpected corpse cleanup journal");
            String state=journal.get("state").getAsString();
            if(state.equals("COMMITTED")||state.equals("ROLLED_BACK")) {
                Path pending=GeometryTransaction.safe(world,PENDING);
                if(Files.exists(pending)) {
                    if(!new String(GeometryTransaction.readSafe(pending),StandardCharsets.UTF_8).equals(GeometryTransaction.markerText(journal)))throw new IOException("Unexpected corpse cleanup marker");
                    Files.delete(pending);
                }
                // No rescan: new gameplay corpses are deliberately retained.
                return journal;
            }
            if(!state.equals("PREPARED")&&!state.equals("ROLLING_BACK"))throw new IOException("Unexpected corpse cleanup transaction state: "+state);
            if(!enabled)throw new IOException("Interrupted corpse cleanup requires migration enabled to resume");
            txn.process(state.equals("ROLLING_BACK"),0);return txn.readJournal();
        }
        if(Files.exists(world.resolve(PENDING)))throw new IOException("Corpse cleanup marker has no recovery journal");
        if(!enabled)return new JsonObject();
        var replacements=new LinkedHashMap<Path,byte[]>();var outcomes=new LinkedHashMap<String,String>();
        long removed=0;int chunks=0;
        for(Path directory:entityDirectories(world)) {
            List<Path> files;
            try(var entries=Files.list(directory)){files=entries.filter(path->path.getFileName().toString().endsWith(".mca")).sorted().toList();}
            for(Path file:files) {
                file=GeometryTransaction.safe(world,world.relativize(file).toString());
                var region=new FlashNpcRegion(file);observed.put(file,region.original);observed.putAll(region.externalOriginals);
                for(var entry:region.chunks.entrySet()) {
                    CompoundTag copy=entry.getValue().copy();long count=removeCorpses(copy);
                    chunks++;
                    if(count>0) {
                        removed+=count;region.changes.put(entry.getKey(),copy);
                        outcomes.put(world.relativize(file).toString().replace('\\','/')+"/"+entry.getKey(),"removed="+count);
                    }
                }
                var changes=region.replacements();
                for(Path path:changes.keySet())if(!observed.containsKey(path))observed.put(path,Files.exists(path)?GeometryTransaction.readSafe(path):null);
                replacements.putAll(changes);
            }
        }
        txn.prepare(BUNDLE,replacements,observed,outcomes,true);
        JsonObject journal=txn.readJournal();journal.addProperty("removedCorpseCount",removed);journal.addProperty("scannedEntityChunks",chunks);txn.writeJournal(journal);
        txn.process(false,0);return txn.readJournal();
    }
    private static List<Path> entityDirectories(Path world)throws IOException {
        Set<Path> result=new TreeSet<>();addDirectory(world,world.resolve("entities"),result);
        try(var roots=Files.list(world)) {
            for(Path root:roots.filter(path->path.getFileName().toString().matches("DIM-?\\d+")).toList())addDirectory(world,root.resolve("entities"),result);
        }
        Path dimensions=GeometryTransaction.safe(world,"dimensions");
        if(Files.exists(dimensions))try(var paths=Files.walk(dimensions)) {
            for(Path path:paths.toList()) {
                if(Files.isSymbolicLink(path))throw new IOException("Redirected dimension storage: "+path);
                if(path.getFileName().toString().equals("entities")&&Files.isDirectory(path))addDirectory(world,path,result);
            }
        }
        return List.copyOf(result);
    }
    private static void addDirectory(Path world,Path path,Set<Path> output)throws IOException {
        path=GeometryTransaction.safe(world,world.relativize(path).toString());
        if(Files.exists(path)) {
            if(!Files.isDirectory(path,LinkOption.NOFOLLOW_LINKS))throw new IOException("Entity storage is not a directory: "+path);
            output.add(path);
        }
    }
    static long removeCorpses(CompoundTag chunk)throws IOException {
        long[] count={0};filterList(chunk,"Entities",count,0);return count[0];
    }
    private static void filterList(CompoundTag owner,String key,long[] removed,int depth)throws IOException {
        if(!owner.contains(key))return;
        if(depth>64 || !(owner.get(key) instanceof ListTag list) || (!list.isEmpty()&&list.getElementType()!=Tag.TAG_COMPOUND))
            throw new IOException("Malformed entity/passenger list: "+key);
        long before=removed[0];ListTag kept=new ListTag();
        for(Tag raw:list) {
            CompoundTag entity=(CompoundTag)raw;
            filterList(entity,"Passengers",removed,depth+1);
            if(CORPSE.equals(entity.getString("id"))) {
                removed[0]++;
                // Preserve any unrelated passengers, promoting them past the removed corpse.
                for(Tag passenger:entity.getList("Passengers",Tag.TAG_COMPOUND))kept.add(passenger);
            } else kept.add(entity);
        }
        if(removed[0]!=before)owner.put(key,kept);
    }
}
