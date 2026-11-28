package com.ashley.npcverification;

import com.google.gson.*;
import com.ashley.blockmigrator.MigrationManager;
import com.ashley.blockmigrator.migration.compat.GeometryStartup;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import com.ashley.crimeadditions.compat.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.shapes.CollisionContext;

/** Actual installed registries and engine, isolated test world only. */
public final class GeometryRuntimeChecks {
    static void check(boolean ok,String text){if(!ok)throw new IllegalStateException(text);}
    static CompoundTag state(JsonObject o){var t=new CompoundTag();t.putString("Name",o.get("Name").getAsString());var p=new CompoundTag();o.getAsJsonObject("Properties").entrySet().forEach(e->p.putString(e.getKey(),e.getValue().getAsString()));t.put("Properties",p);return t;}
    public static void run(MinecraftServer server)throws Exception {
        var out=Path.of(System.getProperty("npc.root")).resolve("outputs/geometry-hank-20261009");var set=MigrationManager.INSTANCE.current();check(set!=null,"Missing compiled migration set");
        var census=JsonParser.parseString(Files.readString(out.resolve("source-geometry.json"))).getAsJsonObject();int blocks=0,prisms=0,catwalks=0;
        for(var entry:census.getAsJsonObject("states").entrySet()) {
            var source=state(JsonParser.parseString(entry.getKey()).getAsJsonObject());var old=BlockStateTag.fromNbt(source);var rule=set.match(old.id(),old);
            var next=rule==null?old:rule.transform().apply(old,rule.target(),null);
            var decoded=NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(),next.toNbt());
            check(!decoded.isAir(),"Source shape lost: "+old);blocks+=entry.getValue().getAsInt();
            if(old.id().startsWith("createdeco:")&&old.id().endsWith("_catwalk")) {
                check(decoded.getBlock() instanceof LegacyCatwalks.Catwalk,"Flat catwalk not compatibility block");
                for(String p:List.of("bottom","north","south","east","west","waterlogged"))check(next.propertyValue(p).equals(old.propertyValue(p)),"Lost catwalk "+p);
                catwalks+=entry.getValue().getAsInt();
            }
            if(old.id().contains("prism")&&!old.id().contains("corner")) {
                var prop=old.hasProperty("axis")?"facing_axis":"facing_dir";String second=old.hasProperty("axis")?"axis":"orientation";
                check(next.propertyValue(prop).equals(old.propertyValue("facing")+"_"+old.propertyValue(second)),"Prism orientation lost");
                check(NbtUtils.writeBlockState(decoded).getCompound("Properties").getString(prop).equals(next.propertyValue(prop)),"Prism codec defaulted");
                prisms+=entry.getValue().getAsInt();
            }
        }
        int shapes=0;
        int prismRepairs=0;
        for(String kind:List.of("framedblocks:framed_prism","framedblocks:framed_sloped_prism","framedblocks:framed_inner_prism")) {
            JsonObject source=null;
            for(var key:census.getAsJsonObject("states").keySet()){var candidate=JsonParser.parseString(key).getAsJsonObject();if(candidate.get("Name").getAsString().equals(kind)){source=candidate;break;}}
            check(source!=null,"Missing source prism variant");String target=kind.equals("framedblocks:framed_inner_prism")?"framedblocks:framed_elevated_inner_prism":kind;
            var block=BuiltInRegistries.BLOCK.get(ResourceLocation.parse(target));var current=NbtUtils.writeBlockState(block.defaultBlockState());
            var chunk=new CompoundTag();var section=new CompoundTag();section.putByte("Y",(byte)0);var bs=new CompoundTag();var palette=new ListTag();palette.add(current);bs.put("palette",palette);section.put("block_states",bs);var sections=new ListTag();sections.add(section);chunk.put("sections",sections);
            var nativeEntity=((net.minecraft.world.level.block.EntityBlock)block).newBlockEntity(BlockPos.ZERO,block.defaultBlockState());check(nativeEntity!=null,"Prism entity factory unavailable");
            var entity=nativeEntity.saveWithFullMetadata(server.registryAccess());var camo=new CompoundTag();camo.putString("type","framedblocks:block");camo.put("state",NbtUtils.writeBlockState(net.minecraft.world.level.block.Blocks.DIAMOND_BLOCK.defaultBlockState()));entity.put("camo",camo);entity.putString("CustomRecoverySentinel","retain this complete entity");var entities=new ListTag();entities.add(entity);chunk.put("block_entities",entities);
            var original=entities.copy();var row=new JsonObject();row.add("source",source);row.add("position",JsonParser.parseString("[0,0,0]"));
            check(GeometryStartup.repairBlock(chunk,row).equals("repaired"),"Already-converted prism default was not repaired: "+kind);check(original.equals(chunk.get("block_entities")),"Prism repair changed camouflage/entity fields");
            var converted=bs.getList("palette",10).getCompound(1);String field=source.getAsJsonObject("Properties").has("axis")?"facing_axis":"facing_dir";String second=field.equals("facing_axis")?"axis":"orientation";
            check(converted.getCompound("Properties").getString(field).equals(source.getAsJsonObject("Properties").get("facing").getAsString()+"_"+source.getAsJsonObject("Properties").get(second).getAsString()),"Repaired prism facing mismatch");
            var decoded=NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(),converted);var loaded=net.minecraft.world.level.block.entity.BlockEntity.loadStatic(BlockPos.ZERO,decoded,entity,server.registryAccess());check(loaded!=null,"Repaired prism entity cannot load");check(loaded.saveWithFullMetadata(server.registryAccess()).getCompound("camo").equals(camo),"Native prism load/save lost current camouflage");
            var once=chunk.copy();check(!GeometryStartup.repairBlock(chunk,row).equals("repaired"),"Repaired orientation was reapplied");check(once.equals(chunk),"Prism repair not idempotent");prismRepairs++;
        }
        for(var block:LegacyCatwalks.MATERIALS.values())for(int bits=0;bits<32;bits++) {
            var s=block.get().defaultBlockState().setValue(LegacyCatwalks.Catwalk.BOTTOM,(bits&16)!=0).setValue(LegacyCatwalks.Catwalk.NORTH,(bits&1)!=0).setValue(LegacyCatwalks.Catwalk.EAST,(bits&2)!=0).setValue(LegacyCatwalks.Catwalk.SOUTH,(bits&4)!=0).setValue(LegacyCatwalks.Catwalk.WEST,(bits&8)!=0);
            var shape=s.getCollisionShape(server.overworld(),BlockPos.ZERO,CollisionContext.empty());double base=(bits&16)!=0?0:-0.125;
            check(Math.abs(shape.min(Direction.Axis.Y)-base)<1e-6,"Incorrect walking plate bottom");
            check(Math.abs(shape.max(Direction.Axis.Y)-(bits%16==0?base+0.125:base+1))<1e-6,"Incorrect plate/rail height");
            var wet=s.setValue(BlockStateProperties.WATERLOGGED,true);check(wet.getFluidState().is(net.minecraft.world.level.material.Fluids.WATER),"Water lost");
            check(NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(),NbtUtils.writeBlockState(wet)).equals(wet),"State roundtrip failed");shapes++;
        }
        var hankTag=NbtIo.read(new java.io.DataInputStream(Files.newInputStream(Path.of(System.getProperty("npc.root")).resolve("reports/flashnpcs-20261007/native-export/npcs/55309ed8-f269-48ca-87af-96700a5f81f8.nbt"))),NbtAccounter.unlimitedHeap());
        var hank=(noppes.npcs.entity.EntityNPCInterface)net.minecraft.world.entity.EntityType.loadEntityRecursive(hankTag,server.overworld(),e->e);check(hank!=null,"Hank fixture missing");
        var original=hank.getPersistentData().getCompound(FlashNpcCompatibility.MARKER).getCompound("source").copy();hank.display.setSkinUrl("");hank.getPersistentData().getCompound(FlashNpcCompatibility.MARKER).remove("hankSkinTemplateChecked");
        FlashNpcCompatibility.Native.recoverHankSkin(hank);check(hank.display.getSkinUrl().equals(FlashNpcCompatibility.Native.HANK_SKIN),"Hank skin not recovered");check(original.equals(hank.getPersistentData().getCompound(FlashNpcCompatibility.MARKER).getCompound("source")),"Hank source changed");
        var saved=new CompoundTag();hank.save(saved);var reloaded=(noppes.npcs.entity.EntityNPCInterface)net.minecraft.world.entity.EntityType.loadEntityRecursive(saved,server.overworld(),e->e);check(reloaded.display.getSkinUrl().equals(FlashNpcCompatibility.Native.HANK_SKIN),"Hank skin not persisted");
        reloaded.display.setSkinUrl("http://example.test/user-edit.png");reloaded.getPersistentData().getCompound(FlashNpcCompatibility.MARKER).remove("hankSkinTemplateChecked");FlashNpcCompatibility.Native.recoverHankSkin(reloaded);check(reloaded.display.getSkinUrl().endsWith("user-edit.png"),"Hank edit overridden");
        reloaded.display.setSkinUrl("");FlashNpcCompatibility.Native.recoverHankSkin(reloaded);check(reloaded.display.getSkinUrl().isEmpty(),"Cleared skin resurrected");
        // Exhaustively check actual enum values, including all legal unobserved orientations.
        int rules=0;var pack=JsonParser.parseString(Files.readString(Path.of(System.getProperty("npc.root")).resolve("src/main/resources/migrations/city_framed_inner_prism.json"))).getAsJsonObject();
        for(var r:pack.getAsJsonArray("rules")){var o=r.getAsJsonObject();var t=new CompoundTag();t.putString("Name",o.get("from").getAsString());var p=new CompoundTag();o.getAsJsonObject("when").entrySet().forEach(e->p.putString(e.getKey(),e.getValue().getAsString()));p.putString("yslope","true");p.putString("waterlogged","true");t.put("Properties",p);var old=BlockStateTag.fromNbt(t);var rule=set.match(old.id(),old);check(rule!=null,"Missing orientation rule");var next=rule.transform().apply(old,rule.target(),null);var decoded=NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(),next.toNbt());String prop=old.hasProperty("axis")?"facing_axis":"facing_dir";check(NbtUtils.writeBlockState(decoded).getCompound("Properties").getString(prop).equals(next.propertyValue(prop)),"Invalid enum pair");rules++;}
        var journal=JsonParser.parseString(Files.readString(server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("blockmigrator-geometry-v1/journal.json"))).getAsJsonObject();check(journal.get("state").getAsString().equals("COMMITTED"),"Startup repair not committed");
        var result=new LinkedHashMap<String,Object>();result.putAll(Map.of("passed",true,"sourceBlocksChecked",blocks,"flatCatwalksChecked",catwalks,"prismsChecked",prisms,"catwalkShapeStates",shapes,"prismOrientationRules",rules,"hankSkinPersistence",true,"hankEditsPreserved",true,"hankSourceUnchanged",true,"startupJournalCommitted",true));result.put("alreadyConvertedPrismVariantsRepaired",prismRepairs);result.put("prismNativeCamouflageRoundtrip",true);
        Files.writeString(out.resolve("runtime-verification.json"),new GsonBuilder().setPrettyPrinting().create().toJson(result));
    }
}
