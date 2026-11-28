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

/** One-time guarded restoration of the verified city's original Neoncraft lettering. */
public final class NeonStartup {
    public static final String DIRECTORY="blockmigrator-neon-v1",PENDING=".neon-migration-pending";
    private NeonStartup(){}
    public static void beforeLevelLoad(MinecraftServer server)throws IOException {run(server.getWorldPath(LevelResource.ROOT),net.neoforged.fml.loading.FMLPaths.GAMEDIR.get(),0,com.ashley.blockmigrator.Config.ENABLED.get());}
    public static JsonObject run(Path world,Path game,int failAfter)throws IOException{return run(world,game,failAfter,true);}
    static JsonObject run(Path world,Path game,int failAfter,boolean enabled)throws IOException {
        world=GeometryTransaction.root(world);game=GeometryTransaction.root(game);
        var observed=new LinkedHashMap<Path,byte[]>();var bundle=FlashNpcBundle.bundled();
        var txn=new GeometryTransaction(world,game,DIRECTORY,PENDING,"Original Neoncraft lettering positions only; every other block and block entity retained");
        if(!FlashNpcStartup.identity(world,bundle,observed)) {
            if(Files.exists(txn.journal)||Files.exists(world.resolve(PENDING)))throw new IOException("Neon repair world identity changed");
            return new JsonObject();
        }
        if(Files.exists(txn.journal)) {
            var journal=txn.readJournal();if(!journal.get("bundleId").getAsString().equals("city-neon-v1"))throw new IOException("Unexpected neon recovery journal");
            String status=journal.get("state").getAsString();
            if(status.equals("COMMITTED")||status.equals("ROLLED_BACK")) {
                Path marker=GeometryTransaction.safe(world,PENDING);
                if(Files.exists(marker)) {if(!new String(GeometryTransaction.readSafe(marker),StandardCharsets.UTF_8).equals(GeometryTransaction.markerText(journal)))throw new IOException("Unexpected terminal neon marker");Files.delete(marker);}
                return journal;
            }
            if(!status.equals("PREPARED")&&!status.equals("ROLLING_BACK"))throw new IOException("Unexpected neon transaction state");
            if(!enabled)throw new IOException("Interrupted neon repair requires BlockMigrator enabled before level load");
            txn.process(status.equals("ROLLING_BACK"),failAfter);return txn.readJournal();
        }
        if(Files.exists(world.resolve(PENDING)))throw new IOException("Neon pending marker has no recovery journal");
        if(!enabled)return new JsonObject();
        if(!BuiltInRegistries.BLOCK.containsKey(ResourceLocation.parse("crimeadditions:neon_letter_a")))throw new IOException("Neon repair requires CrimeAdditions 1.0.18 on the server and clients");
        JsonArray rows;
        try(var input=NeonStartup.class.getResourceAsStream("/compat/city-neon-v1.json")) {
            if(input==null)throw new IOException("Missing original neon inventory");rows=JsonParser.parseReader(new InputStreamReader(input,StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("blocks");
        }
        var regions=new LinkedHashMap<Path,GeometryRegion>();var outcomes=new LinkedHashMap<String,String>();
        for(var raw:rows) {
            var row=raw.getAsJsonObject();Path path=GeometryTransaction.safe(world,row.get("region").getAsString());var region=regions.get(path);
            if(region==null){region=new GeometryRegion(path);regions.put(path,region);observed.put(path,Files.exists(path)?region.original:null);observed.putAll(region.externalOriginals);}
            int slot=row.get("slot").getAsInt();var chunk=region.chunks.get(slot);String key=row.get("region").getAsString()+"/"+row.get("position");
            if(chunk==null){outcomes.put(key,"missing_chunk_preserved");continue;}
            var copy=region.changes.getOrDefault(slot,chunk).copy();String result=repairBlock(copy,row);outcomes.put(key,result);
            if(result.equals("restored"))region.changes.put(slot,copy);
        }
        var replacements=new LinkedHashMap<Path,byte[]>();
        for(var region:regions.values()){var changes=region.replacements();for(Path path:changes.keySet())if(!observed.containsKey(path))observed.put(path,Files.exists(path)?GeometryTransaction.readSafe(path):null);replacements.putAll(changes);}
        txn.prepare("city-neon-v1",replacements,observed,outcomes,true);txn.process(false,failAfter);
        org.slf4j.LoggerFactory.getLogger(NeonStartup.class).info("[BlockMigrator] Neon lettering restored: {}; verified recovery journal {}",outcomes.values().stream().filter("restored"::equals).count(),txn.journal);
        return txn.readJournal();
    }
    public static String repairBlock(CompoundTag chunk,JsonObject row) {
        var p=row.getAsJsonArray("position");int x=p.get(0).getAsInt(),y=p.get(1).getAsInt(),z=p.get(2).getAsInt();var source=row.getAsJsonObject("source");
        for(var raw:chunk.getList("sections",10)) {
            var section=(CompoundTag)raw;if(section.getInt("Y")!=Math.floorDiv(y,16))continue;
            var bs=section.getCompound("block_states");var palette=bs.getList("palette",10);if(palette.isEmpty())return "empty_section_preserved";
            int[] indices=palette.size()==1?new int[4096]:PaletteRepacker.unpack(bs.getLongArray("data"),Math.max(4,PaletteRepacker.ceilLog2(palette.size())));
            int index=Math.floorMod(y,16)*256+Math.floorMod(z,16)*16+Math.floorMod(x,16);var current=palette.getCompound(indices[index]);
            if(current.getString("Name").equals(row.get("target").getAsString()))return "already_compatible_preserved";
            if(!current.getString("Name").equals(row.get("previousTarget").getAsString()))return "different_block_preserved";
            var props=current.getCompound("Properties");var original=source.getAsJsonObject("Properties");
            if(original==null||!original.has("facing"))throw new IllegalStateException("Missing original neon orientation");
            if(!props.getString("facing").equals(original.get("facing").getAsString()))return "changed_orientation_preserved";
            String water=original.has("waterlogged")?original.get("waterlogged").getAsString():"false";
            var nativeId=ResourceLocation.parse(current.getString("Name"));
            boolean nativeDrySchema=!props.contains("waterlogged")&&water.equals("false")&&BuiltInRegistries.BLOCK.containsKey(nativeId)&&BuiltInRegistries.BLOCK.get(nativeId).getStateDefinition().getProperty("waterlogged")==null;
            if(!nativeDrySchema&&!props.getString("waterlogged").equals(water))return "changed_waterlogging_preserved";
            if(!props.getAllKeys().equals(nativeDrySchema?Set.of("facing"):Set.of("facing","waterlogged")))return "changed_properties_preserved";
            var next=current.copy();var nextProps=props.copy();next.putString("Name",row.get("target").getAsString());nextProps.putString("waterlogged",water);nextProps.putString("color",row.get("colour").getAsString());next.put("Properties",nextProps);
            int found=-1;for(int i=0;i<palette.size();i++)if(palette.getCompound(i).equals(next)){found=i;break;}
            if(found<0){found=palette.size();palette.add(next);}indices[index]=found;
            bs.putLongArray("data",PaletteRepacker.pack(indices,Math.max(4,PaletteRepacker.ceilLog2(palette.size()))));return "restored";
        }
        return "missing_section_preserved";
    }
}
