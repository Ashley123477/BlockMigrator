package com.ashley.npcverification;
import com.ashley.crimeadditions.compat.NeonLetters;
import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

/** Exercises native registries, game-mode block interaction, drops, codecs and startup restoration. */
@net.neoforged.fml.common.EventBusSubscriber(modid="npcverification")
public final class NeonRuntimeChecks {
    static MinecraftServer pending;static int ticks;
    public static void start(MinecraftServer server){pending=server;}
    @net.neoforged.bus.api.SubscribeEvent public static void tick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event)throws Exception {
        if(pending==null||++ticks<20)return;var server=pending;pending=null;
        try{run(server);}finally{server.halt(false);}
    }
    static void check(boolean ok,String message){if(!ok)throw new IllegalStateException(message);}
    public static void run(MinecraftServer server)throws Exception {
        Path root=Path.of(System.getProperty("npc.root")),out=root.resolve("outputs/neon-letters-20261009");
        var level=server.overworld();int states=0;
        for(var entry:NeonLetters.GLYPHS.values())for(DyeColor colour:DyeColor.values())for(Direction facing:Direction.values())for(boolean water:List.of(false,true)) {
            var state=entry.get().defaultBlockState().setValue(NeonLetters.Letter.COLOUR,colour).setValue(BlockStateProperties.FACING,facing).setValue(BlockStateProperties.WATERLOGGED,water);
            check(NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(),NbtUtils.writeBlockState(state)).equals(state),"Colour/orientation codec defaulted");
            check(state.getLightEmission()==15,"Light emission changed");check(state.getFluidState().is(net.minecraft.world.level.material.Fluids.WATER)==water,"Waterlogging changed");
            var picked=NeonLetters.stack(state);check(picked.get(DataComponents.BLOCK_STATE).properties().get("color").equals(colour.getName()),"Pick block lost colour");
            var saved=picked.save(server.registryAccess());check(ItemStack.matches(picked,ItemStack.parseOptional(server.registryAccess(),(CompoundTag)saved)),"Item colour did not save/load");
            var drops=Block.getDrops(state,level,BlockPos.ZERO,null);check(drops.size()==1&&drops.getFirst().get(DataComponents.BLOCK_STATE).properties().get("color").equals(colour.getName()),"Drop lost colour");states++;
        }
        var fixture=new BlockPos(8000,200,8000);level.getChunkAt(fixture);var previous=level.getBlockState(fixture);
        var player=FakePlayerFactory.getMinecraft(level);
        player.setPos(8000.5,200,8000.5);player.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
        int interactions=0;var nativeGlyphs=JsonParser.parseString(Files.readString(root.resolve("crime-npc-compat/src/main/resources/compat/neon-native-glyphs.json"))).getAsJsonObject();
        try {
            for(var entry:nativeGlyphs.entrySet())for(DyeColor colour:DyeColor.values()) {
                var nativeBlock=BuiltInRegistries.BLOCK.get(ResourceLocation.parse(entry.getKey()));check(nativeBlock!=Blocks.AIR,"Missing native glyph "+entry.getKey());
                Direction facing=Direction.values()[interactions%6];var state=nativeBlock.defaultBlockState().setValue(BlockStateProperties.FACING,facing);
                boolean water=state.hasProperty(BlockStateProperties.WATERLOGGED)&&(interactions&1)==0;
                if(state.hasProperty(BlockStateProperties.WATERLOGGED))state=state.setValue(BlockStateProperties.WATERLOGGED,water);level.setBlock(fixture,state,Block.UPDATE_ALL);
                var hand=(interactions&1)==0?InteractionHand.MAIN_HAND:InteractionHand.OFF_HAND;var dye=new ItemStack(DyeItem.byColor(colour),2);player.setItemInHand(hand,dye);
                var result=player.gameMode.useItemOn(player,level,dye,hand,new BlockHitResult(Vec3.atCenterOf(fixture),Direction.NORTH,fixture,false));
                check(result.consumesAction(),"Native dye interaction not handled: "+entry.getKey()+"/"+colour+"/"+hand+" result="+result+" mayBuild="+player.mayBuild()+" mayInteract="+level.mayInteract(player,fixture)+" current="+level.getBlockState(fixture));var actual=level.getBlockState(fixture);check(actual.getBlock()==NeonLetters.GLYPHS.get(entry.getValue().getAsString()).get(),"Native glyph changed incorrectly");
                check(actual.getValue(NeonLetters.Letter.COLOUR)==colour&&actual.getValue(BlockStateProperties.FACING)==facing&&actual.getValue(BlockStateProperties.WATERLOGGED)==water,"Dye lost colour/orientation/water");check(dye.getCount()==1,"Dye did not consume exactly one held item");
                player.gameMode.useItemOn(player,level,dye,hand,new BlockHitResult(Vec3.atCenterOf(fixture),Direction.NORTH,fixture,false));check(dye.getCount()==1,"Same-colour dye consumed again");interactions++;
            }
            player.gameMode.changeGameModeForPlayer(GameType.CREATIVE);var dye=new ItemStack(Items.BLUE_DYE,2);player.setItemInHand(InteractionHand.OFF_HAND,dye);player.gameMode.useItemOn(player,level,dye,InteractionHand.OFF_HAND,new BlockHitResult(Vec3.atCenterOf(fixture),Direction.NORTH,fixture,false));check(dye.getCount()==2,"Creative mode consumed dye");
            var guarded=level.getBlockState(fixture);player.gameMode.changeGameModeForPlayer(GameType.ADVENTURE);var red=new ItemStack(Items.RED_DYE,2);player.setItemInHand(InteractionHand.MAIN_HAND,red);player.gameMode.useItemOn(player,level,red,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(fixture),Direction.NORTH,fixture,false));check(level.getBlockState(fixture).equals(guarded)&&red.getCount()==2,"Adventure restriction bypassed");
            player.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
        } finally{level.setBlock(fixture,previous,Block.UPDATE_ALL);}
        Path world=server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT);
        var journal=JsonParser.parseString(Files.readString(world.resolve("blockmigrator-neon-v1/journal.json"))).getAsJsonObject();check(journal.get("state").getAsString().equals("COMMITTED"),"Neon startup did not commit");
        var inventory=JsonParser.parseString(Files.readString(out.resolve("source-neon.json"))).getAsJsonObject().getAsJsonArray("blocks");int restored=0;
        for(var raw:inventory){var row=raw.getAsJsonObject();String key=row.get("region").getAsString()+"/"+row.get("position");if(!journal.getAsJsonObject("blocks").get(key).getAsString().equals("restored"))continue;var p=row.getAsJsonArray("position");var pos=new BlockPos(p.get(0).getAsInt(),p.get(1).getAsInt(),p.get(2).getAsInt());var actual=level.getBlockState(pos);check(BuiltInRegistries.BLOCK.getKey(actual.getBlock()).toString().equals(row.get("target").getAsString()),"Restored city glyph missing");check(actual.getValue(NeonLetters.Letter.COLOUR).getName().equals(row.get("colour").getAsString()),"Original city colour lost");check(actual.getValue(BlockStateProperties.FACING).getName().equals(row.getAsJsonObject("source").getAsJsonObject("Properties").get("facing").getAsString()),"Original city facing lost");restored++;}
        check(restored>0,"No city lettering recovered");
        var result=new LinkedHashMap<String,Object>(Map.of("passed",true,"glyphs",40,"colourOrientationWaterStates",states,"nativeDyeInteractions",interactions,"nativeVariants",nativeGlyphs.size(),"colours",16,"startupRestoredBlocksLoaded",restored,"creativeNoCost",true,"sameColourNoCost",true,"dropsPickAndItemPersistence",true));result.put("adventureRestriction",true);result.put("blockMigratorLoaded",net.neoforged.fml.ModList.get().isLoaded("blockmigrator"));
        Files.writeString(out.resolve(result.get("blockMigratorLoaded").equals(true)?"runtime-verification.json":"runtime-without-migrator.json"),new GsonBuilder().setPrettyPrinting().create().toJson(result));
    }
}
