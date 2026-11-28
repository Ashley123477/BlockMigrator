package com.ashley.blockmigrator.migration.compat;

import com.google.gson.*;
import com.ashley.blockmigrator.migration.palette.PaletteRepacker;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

/** One-time repair of known bad conversions, before region storage is opened. */
public final class FantasyDoorStartup {
    private FantasyDoorStartup(){}
    public static final String DIRECTORY="blockmigrator-fantasy-doors-v1",PENDING=".fantasy-door-migration-pending";
    public static void beforeLevelLoad(MinecraftServer server)throws IOException {
        Path world=server.getWorldPath(LevelResource.ROOT);
        run(world,net.neoforged.fml.loading.FMLPaths.GAMEDIR.get(),0,com.ashley.blockmigrator.Config.ENABLED.get());
    }
    public static JsonObject run(Path world,Path game,int failAfter)throws IOException {
        return run(world,game,failAfter,true);
    }
    static JsonObject run(Path world,Path game,int failAfter,boolean enabled)throws IOException {
        world=GeometryTransaction.root(world);game=GeometryTransaction.root(game);
        var bundle=FlashNpcBundle.bundled();var observed=new LinkedHashMap<Path,byte[]>();
        var txn=new GeometryTransaction(world,game,DIRECTORY,PENDING,"Verified original Fantasy Furniture door cells only; all other blocks and every block entity retained");
        if(!FlashNpcStartup.identity(world,bundle,observed)) {
            if(Files.exists(txn.journal)||Files.exists(world.resolve(PENDING)))throw new IOException("Geometry repair world identity changed");
            return new JsonObject();
        }
        if(Files.exists(txn.journal)) {
            var journal=txn.readJournal();
            if(!journal.get("bundleId").getAsString().equals("fantasy-door-orientation-v1"))throw new IOException("Unexpected geometry journal");
            String state=journal.get("state").getAsString();
            if(state.equals("COMMITTED")||state.equals("ROLLED_BACK")) {
                // A crash can occur after recording completion but before unlinking the marker.
                Path pending=GeometryTransaction.safe(world,PENDING);
                if(Files.exists(pending)) {
                    if(!new String(GeometryTransaction.readSafe(pending),StandardCharsets.UTF_8).equals(GeometryTransaction.markerText(journal)))throw new IOException("Unexpected terminal geometry marker");
                    Files.delete(pending);
                }
                return journal;
            }
            if(!state.equals("PREPARED")&&!state.equals("ROLLING_BACK"))throw new IOException("Unexpected geometry transaction state: "+state);
            if(!enabled)throw new IOException("Interrupted geometry repair requires BlockMigrator enabled to resume before level load");
            txn.process(state.equals("ROLLING_BACK"),failAfter);return txn.readJournal();
        }
        if(Files.exists(world.resolve(PENDING)))throw new IOException("Geometry pending marker has no recovery journal");
        if(!enabled)return new JsonObject();
        JsonArray rows;
        try(InputStream input=FantasyDoorStartup.class.getResourceAsStream("/compat/fantasy-door-orientation-v1.json")) {
            if(input==null)throw new IOException("Missing verified geometry inventory");
            rows=JsonParser.parseReader(new InputStreamReader(input,StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("blocks");
        }
        if(bundle.manifest.has("protectedOriginalWorld")&&world.equals(Path.of(bundle.manifest.get("protectedOriginalWorld").getAsString()).toAbsolutePath().normalize()))throw new IOException("Original source world is protected");
        var regions=new LinkedHashMap<Path,GeometryRegion>();var outcomes=new LinkedHashMap<String,String>();
        var selected=new HashMap<String,Set<Integer>>();for(var raw:rows){var row=raw.getAsJsonObject();selected.computeIfAbsent(row.get("region").getAsString(),key->new HashSet<>()).add(row.get("slot").getAsInt());}
        for(var raw:rows) {
            var row=raw.getAsJsonObject();String relative=row.get("region").getAsString();
            Path path=GeometryTransaction.safe(world,relative);
            var region=regions.get(path);
            if(region==null){region=new GeometryRegion(path,selected.get(relative));regions.put(path,region);observed.put(path,Files.exists(path)?region.original:null);observed.putAll(region.externalOriginals);}
            int slot=row.get("slot").getAsInt();var chunk=region.chunks.get(slot);
            String key=relative+"/"+row.get("position");
            if(chunk==null){outcomes.put(key,"missing_chunk_preserved");continue;}
            // Stage only copies: a failed preflight never touches region files.
            var copy=region.changes.getOrDefault(slot,chunk).copy();
            String result=repairBlock(copy,row);
            outcomes.put(key,result);
            if(result.equals("repaired"))region.changes.put(slot,copy);
        }
        var replacements=new LinkedHashMap<Path,byte[]>();
        for(var region:regions.values()) {
            var changes=region.replacements();for(Path p:changes.keySet())if(!observed.containsKey(p))observed.put(p,Files.exists(p)?GeometryTransaction.readSafe(p):null);
            replacements.putAll(changes);
        }
        txn.prepare("fantasy-door-orientation-v1",replacements,observed,outcomes,true);
        txn.process(false,failAfter);
        var result=txn.readJournal();
        org.slf4j.LoggerFactory.getLogger(FantasyDoorStartup.class).info("[BlockMigrator] Fantasy door orientation repair committed: {} blocks repaired; journal {}",outcomes.values().stream().filter("repaired"::equals).count(),txn.journal);
        return result;
    }
    /** Preserves all block entities and all unrelated positions, including palette neighbours. */
    public static String repairBlock(CompoundTag chunk,JsonObject row) {
        var position=row.getAsJsonArray("position");int x=position.get(0).getAsInt(),y=position.get(1).getAsInt(),z=position.get(2).getAsInt();
        for(var raw:chunk.getList("sections",10)) {
            var section=(CompoundTag)raw;if(section.getInt("Y")!=Math.floorDiv(y,16))continue;
            var bs=section.getCompound("block_states");var palette=bs.getList("palette",10);if(palette.isEmpty())return "empty_section_preserved";
            int[] indices=palette.size()==1?new int[4096]:PaletteRepacker.unpack(bs.getLongArray("data"),Math.max(4,PaletteRepacker.ceilLog2(palette.size())));
            int index=Math.floorMod(y,16)*256+Math.floorMod(z,16)*16+Math.floorMod(x,16);var current=palette.getCompound(indices[index]);
            var expected=row.getAsJsonObject("incorrect");var corrected=row.getAsJsonObject("correct");
            if(!current.getString("Name").equals(expected.get("Name").getAsString()))return "different_block_preserved";
            var properties=current.getCompound("Properties");var old=expected.getAsJsonObject("Properties");
            for(String key:List.of("hinge","multi_block_index"))if(!properties.getString(key).equals(old.get(key).getAsString()))return "changed_door_preserved";
            String facing=properties.getString("facing"),target=corrected.getAsJsonObject("Properties").get("facing").getAsString();
            if(facing.equals(target))return "already_correct";
            if(!facing.equals(old.get("facing").getAsString()))return "changed_orientation_preserved";
            var next=current.copy();var props=properties.copy();props.putString("facing",target);next.put("Properties",props);
            // Appending one distinct entry can cross 16/32/64 palette boundaries.
            int found=-1;for(int i=0;i<palette.size();i++)if(palette.getCompound(i).equals(next)){found=i;break;}
            if(found<0){found=palette.size();palette.add(next);}indices[index]=found;
            if(palette.size()>1)bs.putLongArray("data",PaletteRepacker.pack(indices,Math.max(4,PaletteRepacker.ceilLog2(palette.size()))));
            return "repaired";
        }
        return "missing_section_preserved";
    }
}
