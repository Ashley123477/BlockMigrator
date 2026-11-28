package com.ashley.blockmigrator.migration.compat;
import com.ashley.blockmigrator.TestSupport;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class TradeSheetVanillaRegistryTest {
 @Test void retainedSheetVanillaItemsAreRegisteredInMinecraft1211() {
  TestSupport.ensureBootstrapped();
  for(String id:new String[]{"minecraft:allium","minecraft:amethyst_shard","minecraft:andesite","minecraft:apple","minecraft:azalea_leaves","minecraft:azure_bluet","minecraft:bamboo","minecraft:beetroot","minecraft:beetroot_soup","minecraft:big_dripleaf","minecraft:birch_leaves","minecraft:birch_sapling","minecraft:black_dye","minecraft:blue_dye","minecraft:blue_orchid","minecraft:bread","minecraft:brown_mushroom","minecraft:cactus","minecraft:carrot","minecraft:chicken_spawn_egg","minecraft:chorus_flower","minecraft:chorus_fruit","minecraft:coal","minecraft:cobbled_deepslate","minecraft:cobblestone","minecraft:cocoa_beans","minecraft:cornflower","minecraft:cow_spawn_egg","minecraft:dandelion","minecraft:dark_oak_leaves","minecraft:dark_oak_sapling","minecraft:dead_bush","minecraft:diamond","minecraft:diorite","minecraft:dirt","minecraft:egg","minecraft:emerald","minecraft:ender_pearl","minecraft:feather","minecraft:flowering_azalea_leaves","minecraft:glow_berries","minecraft:glow_ink_sac","minecraft:glow_lichen","minecraft:glowstone","minecraft:gold_ingot","minecraft:golden_apple","minecraft:granite","minecraft:grass_block","minecraft:green_dye","minecraft:hay_block","minecraft:ice","minecraft:ink_sac","minecraft:iron_ingot","minecraft:jungle_leaves","minecraft:jungle_sapling","minecraft:kelp","minecraft:lava_bucket","minecraft:leather","minecraft:lilac","minecraft:lily_of_the_valley","minecraft:lily_pad","minecraft:melon","minecraft:melon_seeds","minecraft:nether_wart","minecraft:oak_leaves","minecraft:oak_log","minecraft:oak_sapling","minecraft:orange_tulip","minecraft:oxeye_daisy","minecraft:paper","minecraft:peony","minecraft:pig_spawn_egg","minecraft:pink_tulip","minecraft:poppy","minecraft:potato","minecraft:pumpkin","minecraft:pumpkin_seeds","minecraft:rabbit_foot","minecraft:red_dye","minecraft:red_mushroom","minecraft:red_tulip","minecraft:redstone","minecraft:rose_bush","minecraft:rotten_flesh","minecraft:sheep_spawn_egg","minecraft:shulker_shell","minecraft:slime_ball","minecraft:small_dripleaf","minecraft:snowball","minecraft:sponge","minecraft:spore_blossom","minecraft:spruce_leaves","minecraft:spruce_sapling","minecraft:string","minecraft:sugar_cane","minecraft:sunflower","minecraft:sweet_berries","minecraft:vine","minecraft:wheat","minecraft:wheat_seeds","minecraft:white_tulip","minecraft:wither_rose","minecraft:yellow_dye"}) {
   var location=ResourceLocation.parse(id);
   assertTrue(BuiltInRegistries.ITEM.containsKey(location),id);
   assertNotEquals(Items.AIR,BuiltInRegistries.ITEM.get(location),id);
  }
 }
}
