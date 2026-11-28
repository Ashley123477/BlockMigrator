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

/** Recovers verified original fence gates affected by the reused framed_gate registry ID. */
public final class FramedFenceGateStartup {
    private FramedFenceGateStartup(){}
    public static final String DIRECTORY="blockmigrator-framed-fence-gates-v1", PENDING=".framed-fence-gate-migration-pending";
    private static final String BUNDLE="framed-fence-gates-v1", TARGET="framedblocks:framed_fence_gate";
    public static void beforeLevelLoad(MinecraftServer server)throws IOException {
        run(server.getWorldPath(LevelResource.ROOT),net.neoforged.fml.loading.FMLPaths.GAMEDIR.get(),0,
                com.ashley.blockmigrator.Config.ENABLED.get(),true);
    }
    public static JsonObject run(Path world,Path game,int failAfter)throws IOException {
        return run(world,game,failAfter,true,false);
    }
    static JsonObject run(Path world,Path game,int failAfter,boolean enabled,boolean checkRegistry)throws IOException {
        world=GeometryTransaction.root(world);game=GeometryTransaction.root(game);
        var bundle=FlashNpcBundle.bundled();var observed=new LinkedHashMap<Path,byte[]>();
        var txn=new GeometryTransaction(world,game,DIRECTORY,PENDING,"Verified original fence gate cells only; all block entities and unrelated cells retained");
        if(!FlashNpcStartup.identity(world,bundle,observed)) {
            if(Files.exists(txn.journal)||Files.exists(world.resolve(PENDING)))throw new IOException("Fence gate repair world identity changed");
            return new JsonObject();
        }
        if(Files.exists(txn.journal)) {
            var journal=txn.readJournal();
            if(!journal.get("bundleId").getAsString().equals(BUNDLE))throw new IOException("Unexpected fence gate journal");
            String state=journal.get("state").getAsString();
            if(state.equals("COMMITTED")||state.equals("ROLLED_BACK")) {
                Path pending=GeometryTransaction.safe(world,PENDING);
                if(Files.exists(pending)) {
                    if(!new String(GeometryTransaction.readSafe(pending),StandardCharsets.UTF_8).equals(GeometryTransaction.markerText(journal)))throw new IOException("Unexpected terminal fence gate marker");
                    Files.delete(pending);
                }
                return journal;
            }
            if(!state.equals("PREPARED")&&!state.equals("ROLLING_BACK"))throw new IOException("Unexpected fence gate transaction state: "+state);
            if(!enabled)throw new IOException("Interrupted fence gate repair requires BlockMigrator enabled before level load");
            txn.process(state.equals("ROLLING_BACK"),failAfter);return txn.readJournal();
        }
        if(Files.exists(world.resolve(PENDING)))throw new IOException("Fence gate marker has no recovery journal");
        if(!enabled)return new JsonObject();
        if(checkRegistry&&!BuiltInRegistries.BLOCK.containsKey(ResourceLocation.parse(TARGET)))throw new IOException("Fence gate repair requires FramedBlocks with "+TARGET);
        if(bundle.manifest.has("protectedOriginalWorld")&&world.equals(Path.of(bundle.manifest.get("protectedOriginalWorld").getAsString()).toAbsolutePath().normalize()))throw new IOException("Original source world is protected");
        JsonArray rows;
        try(InputStream input=FramedFenceGateStartup.class.getResourceAsStream("/compat/"+BUNDLE+".json")) {
            if(input==null)throw new IOException("Missing verified fence gate inventory");
            rows=JsonParser.parseReader(new InputStreamReader(input,StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("blocks");
        }
        var selected=new HashMap<String,Set<Integer>>();
        for(var raw:rows){var row=raw.getAsJsonObject();selected.computeIfAbsent(row.get("region").getAsString(),key->new HashSet<>()).add(row.get("slot").getAsInt());}
        var regions=new LinkedHashMap<Path,GeometryRegion>();var outcomes=new LinkedHashMap<String,String>();
        for(var raw:rows) {
            var row=raw.getAsJsonObject();String relative=row.get("region").getAsString();
            Path path=GeometryTransaction.safe(world,relative);var region=regions.get(path);
            if(region==null){region=new GeometryRegion(path,selected.get(relative));regions.put(path,region);observed.put(path,Files.exists(path)?region.original:null);observed.putAll(region.externalOriginals);}
            int slot=row.get("slot").getAsInt();var chunk=region.chunks.get(slot);String key=relative+"/"+row.get("position");
            if(chunk==null){outcomes.put(key,"missing_chunk_preserved");continue;}
            var copy=region.changes.getOrDefault(slot,chunk).copy();String result=repairBlock(copy,row);outcomes.put(key,result);
            if(result.equals("repaired"))region.changes.put(slot,copy);
        }
        var replacements=new LinkedHashMap<Path,byte[]>();
        for(var region:regions.values()) {
            var changes=region.replacements();for(Path p:changes.keySet())if(!observed.containsKey(p))observed.put(p,Files.exists(p)?GeometryTransaction.readSafe(p):null);
            replacements.putAll(changes);
        }
        txn.prepare(BUNDLE,replacements,observed,outcomes,true);txn.process(false,failAfter);
        org.slf4j.LoggerFactory.getLogger(FramedFenceGateStartup.class).info("[BlockMigrator] Framed fence gate repair committed: {} blocks repaired; journal {}",outcomes.values().stream().filter("repaired"::equals).count(),txn.journal);
        return txn.readJournal();
    }

    /** Retains current open/powered/light properties and every byte of block-entity data. */
    public static String repairBlock(CompoundTag chunk,JsonObject row) {
        var p=row.getAsJsonArray("position");int x=p.get(0).getAsInt(),y=p.get(1).getAsInt(),z=p.get(2).getAsInt();
        for(var raw:chunk.getList("sections",Tag.TAG_COMPOUND)) {
            var section=(CompoundTag)raw;if(section.getInt("Y")!=Math.floorDiv(y,16))continue;
            var bs=section.getCompound("block_states");var palette=bs.getList("palette",Tag.TAG_COMPOUND);if(palette.isEmpty())return "empty_section_preserved";
            int[] indices=palette.size()==1?new int[4096]:PaletteRepacker.unpack(bs.getLongArray("data"),Math.max(4,PaletteRepacker.ceilLog2(palette.size())));
            int index=Math.floorMod(y,16)*256+Math.floorMod(z,16)*16+Math.floorMod(x,16);var current=palette.getCompound(indices[index]);
            if(current.getString("Name").equals(TARGET))return "already_correct";
            if(!current.getString("Name").equals("framedblocks:framed_gate"))return "different_block_preserved";
            var props=current.getCompound("Properties");var old=row.getAsJsonObject("source").getAsJsonObject("Properties");
            if(!props.getString("facing").equals(old.get("facing").getAsString()))return "changed_orientation_preserved";
            if(!props.contains("in_wall")) {
                if(!props.getString("hinge").equals("left"))return "changed_hinge_preserved";
                // A different camouflage suggests this is a subsequently replaced modern gate.
                var entity=chunk.getList("block_entities",Tag.TAG_COMPOUND).stream().map(CompoundTag.class::cast)
                        .filter(e->e.getInt("x")==x&&e.getInt("y")==y&&e.getInt("z")==z).findFirst().orElse(null);
                if(entity==null||!entity.getString("id").equals("framedblocks:framed_tile"))return "changed_entity_preserved";
                var camo=entity.getCompound("camo");
                if(!camo.getString("type").equals("framedblocks:block")||!jsonState(camo.getCompound("state")).equals(row.getAsJsonObject("expectedCamoState")))return "changed_material_preserved";
            }
            var replacement=new CompoundTag();replacement.putString("Name",TARGET);var corrected=new CompoundTag();
            for(String key:List.of("facing","open","powered")) {
                String value=props.getString(key);
                if(key.equals("facing")?!List.of("north","east","south","west").contains(value):!List.of("false","true").contains(value))return "invalid_state_preserved";
                corrected.putString(key,value);
            }
            for(String key:List.of("glowing","propagates_skylight"))corrected.putString(key,props.contains(key)?props.getString(key):"false");
            corrected.putString("in_wall",props.contains("in_wall")?props.getString("in_wall"):old.get("in_wall").getAsString());replacement.put("Properties",corrected);
            int found=-1;for(int i=0;i<palette.size();i++)if(palette.getCompound(i).equals(replacement)){found=i;break;}
            if(found<0){found=palette.size();palette.add(replacement);}indices[index]=found;
            bs.putLongArray("data",PaletteRepacker.pack(indices,Math.max(4,PaletteRepacker.ceilLog2(palette.size()))));return "repaired";
        }
        return "missing_section_preserved";
    }
    private static JsonObject jsonState(CompoundTag state) {
        var json=new JsonObject();json.addProperty("Name",state.getString("Name"));var props=state.getCompound("Properties");
        if(!props.isEmpty()){var values=new JsonObject();props.getAllKeys().forEach(k->values.addProperty(k,props.getString(k)));json.add("Properties",values);}return json;
    }
}
