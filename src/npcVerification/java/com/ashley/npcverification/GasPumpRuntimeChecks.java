package com.ashley.npcverification;

import com.ashley.blockmigrator.MigrationManager;
import com.ashley.blockmigrator.migration.*;
import com.ashley.blockmigrator.migration.compat.ChunkMigration;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/** Test-only registry, native block-entity roundtrip and real restoration function checks. */
@EventBusSubscriber(modid="npcverification")
public final class GasPumpRuntimeChecks {
    static MinecraftServer server;static JsonArray pumps;static int ticks;static BlockPos edited;static boolean complete;
    static Path output=Path.of(System.getProperty("npc.root")).resolve("outputs/gas-pumps-20261009");
    static void check(boolean ok,String text){if(!ok)throw new IllegalStateException(text);}
    public static void run(MinecraftServer value)throws Exception {
        server=value;var set=MigrationManager.INSTANCE.current();check(set!=null,"No compiled mapping");
        check("nifty:gas_pump".equals(set.compatibility().entityByBlock().get("nifty:gas_pump")),"Nifty native entity factory not captured");
        for(String facing:List.of("north","east","south","west")) {
            var old=BlockStateTag.of("car:gas_station",Map.of("facing",StringTag.valueOf(facing)));var rule=set.match(old.id(),old);
            check(rule!=null&&rule.targetId().equals("nifty:gas_pump"),"Pump rule superseded");
            var result=rule.transform().apply(old,rule.target(),null);check(result.propertyValue("facing").equals(facing),"Facing changed");
        }
        check(set.match("car:gas_station_top",BlockStateTag.ofId("car:gas_station_top")).targetId().equals("minecraft:air"),"Top makes duplicate pump");
        var source=new CompoundTag();source.putString("id","car:gas_station");source.putInt("Fuel",16000);source.putInt("x",0);source.putInt("y",0);source.putInt("z",0);
        var items=new ListTag();var item=new CompoundTag();item.putString("id","car:key");item.putByte("Count",(byte)1);items.add(item);source.put("Items",items);
        var chunk=new CompoundTag();var entities=new ListTag();entities.add(source.copy());chunk.put("block_entities",entities);
        var palette=new ListTag();palette.add(BlockStateTag.of("car:gas_station",Map.of("facing",StringTag.valueOf("east"))).toNbt());
        var blocks=new CompoundTag();blocks.put("palette",palette);var section=new CompoundTag();section.putByte("Y",(byte)0);section.put("block_states",blocks);var sections=new ListTag();sections.add(section);chunk.put("sections",sections);
        var outcome=ChunkMigration.migrateChunk("minecraft:overworld",0,0,chunk,set,new MigrationStatistics(),new EncounterReporter(0),null,false);
        check(!outcome.aborted(),"Full migration pipeline aborted");
        var tag=chunk.getList("block_entities",10).getCompound(0);check(tag.getString("id").equals("nifty:gas_pump"),"Legacy entity handed to decoder");
        check(tag.getCompound("NeoForgeData").getCompound("blockmigrator:legacy_gas_pump").equals(source),"Full pipeline altered recovery data");
        var block=net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.parse("nifty:gas_pump"));
        var nativeEntity=BlockEntity.loadStatic(BlockPos.ZERO,block.defaultBlockState(),tag,server.registryAccess());check(nativeEntity!=null,"Native Nifty entity load failed");
        var saved=nativeEntity.saveWithFullMetadata(server.registryAccess());check(saved.getCompound("NeoForgeData").getCompound("blockmigrator:legacy_gas_pump").equals(source),"Native save lost recovery archive");
        pumps=JsonParser.parseString(Files.readString(output.resolve("gas-pump-audit.json"))).getAsJsonObject().getAsJsonArray("pumps");
        var first=pumps.get(0).getAsJsonObject().getAsJsonArray("position");edited=new BlockPos(first.get(0).getAsInt(),first.get(1).getAsInt(),first.get(2).getAsInt());
        server.overworld().setBlockAndUpdate(edited,net.minecraft.world.level.block.Blocks.DIAMOND_BLOCK.defaultBlockState());
        check(server.getFunctions().get(net.minecraft.resources.ResourceLocation.parse("blockmigrator:restore_gas_pumps")).isPresent(),"Repair data pack failed to load");
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"function blockmigrator:restore_gas_pumps");
    }
    @SubscribeEvent public static void tick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event)throws Exception {
        if(server==null||complete||++ticks<180)return;
        try {
            int checked=0;
            for(var raw:pumps) {
                var row=raw.getAsJsonObject();var p=row.getAsJsonArray("position");var pos=new BlockPos(p.get(0).getAsInt(),p.get(1).getAsInt(),p.get(2).getAsInt());var state=server.overworld().getBlockState(pos);
                if(pos.equals(edited)){check(state.is(net.minecraft.world.level.block.Blocks.DIAMOND_BLOCK),"Repair overwrote an edited block");continue;}
                check(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString().equals("nifty:gas_pump"),"Repair failed at "+pos+": "+state);
                check(state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING).getName().equals(row.getAsJsonObject("targetState").getAsJsonObject("Properties").get("facing").getAsString()),"Restored facing mismatch");
                check(server.overworld().getBlockEntity(pos)!=null,"Restored pump has no native block entity");check(server.overworld().getBlockState(pos.above()).isAir(),"Duplicate upper pump");checked++;
            }
            check(checked==27,"Incomplete pump inventory");
            Files.writeString(output.resolve("runtime-verification.json"),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("passed",true,"restoredPumps",checked,"editedLocationPreserved",true,"allFourFacings",true,"nativeEntityRoundtrip",true,"fullPipelineRecoveryExact",true,"legacyTopRemoved",true,"scope","Dedicated server on an isolated world copy; one of 28 locations deliberately edited to prove skip guard")));
        }catch(Throwable error){Files.writeString(output.resolve("runtime-failure.txt"),error.toString());throw error;}
        finally {complete=true;server.halt(false);}
    }
}
