package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.TestSupport;
import com.ashley.blockmigrator.migration.*;
import com.ashley.blockmigrator.migration.compile.*;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.*;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RemainingCityMigrationTest {
    @BeforeAll static void setup(){TestSupport.ensureBootstrapped();}
    private static CompiledMigrationSet set(String oldId,String target,Map<String,Object> metadata,Set<String> modern) {
        var targetMetadata=TargetStateMetadata.of(target,Blocks.STONE);
        var rule=CompiledMigrationRule.of(oldId,null,MigrationAction.MIGRATE,MigrationClass.SAFE_AUTO_VISUAL_CHANGE,
                "test",0,target,targetMetadata,CompiledPropertyTransform.compile(null,targetMetadata),null,metadata);
        return compiled(Map.of(oldId,CompiledMigrationSet.RuleEntry.direct(rule)),modern);
    }
    private static CompiledMigrationSet compiled(Map<String,CompiledMigrationSet.RuleEntry> rules,Set<String> modern) {
        try {
            var ctor=CompiledMigrationSet.class.getDeclaredConstructor(Map.class,Map.class,Set.class,Set.class,List.class,
                    MigrationStatistics.class,String.class,BlockStateTag.class,boolean.class,EncounterPolicy.class,BlockStateTag.class,int.class);
            ctor.setAccessible(true);
            return ctor.newInstance(rules,Map.of(),Set.of(),modern,List.of(),new MigrationStatistics(),null,null,false,EncounterPolicy.REPORT,null,rules.size());
        } catch(ReflectiveOperationException ex){throw new AssertionError(ex);}
    }
    @Test void wallLanternVariantPreflightIsTransactionalAndRetainsNativeLegacyData() {
        var entity=CityPreservationTest.entity("supplementaries:wall_lantern");
        entity.put("Lantern",BlockStateTag.ofId("minecraft:soul_lantern").toNbt());entity.putBoolean("IsRedstone",false);
        var chunk=CityPreservationTest.chunk(entity,"supplementaries:wall_lantern");var before=chunk.copy();
        var set=set("supplementaries:wall_lantern","amendments:wall_lantern",Map.of(),Set.of());
        var snapshot=new CompatibilitySnapshot(Set.of(),Map.of(),Map.of(),Set.of("amendments:wall_lantern"),
                Map.of("amendments:wall_lantern","amendments:wall_lantern"),
                Map.of("minecraft:soul_lantern","amendments:soul_wall_lantern"));
        var plan=WallLanternMigration.prepare(chunk,set,snapshot);
        assertTrue(plan.errors().isEmpty());assertEquals(1,plan.replacements().size());assertEquals(before,chunk);
        plan.commit(chunk);var converted=CityPreservationTest.get(chunk);
        assertEquals("amendments:wall_lantern",converted.getString("id"));
        assertEquals(entity.get("Lantern"),converted.get("Lantern"));assertFalse(converted.getBoolean("IsRedstone"));
        var missing=WallLanternMigration.prepare(before,set,new CompatibilitySnapshot(Set.of(),Map.of(),Map.of()));
        assertFalse(missing.errors().isEmpty());assertEquals(before,CityPreservationTest.chunk(entity,"supplementaries:wall_lantern"));
    }
    @Test void wallLanternNestedRenameUsesCompiledRuleAndRejectsUnavailableVariants() {
        var entity=CityPreservationTest.entity("supplementaries:wall_lantern");entity.put("Lantern",BlockStateTag.ofId("supplementaries:copper_lantern").toNbt());
        var chunk=CityPreservationTest.chunk(entity,"supplementaries:wall_lantern");
        var base=set("supplementaries:wall_lantern","amendments:wall_lantern",Map.of(),Set.of());
        var held=set("supplementaries:copper_lantern","suppsquared:copper_lantern",Map.of(),Set.of());
        var rules=new HashMap<String,CompiledMigrationSet.RuleEntry>();rules.put("supplementaries:wall_lantern",CompiledMigrationSet.RuleEntry.direct(base.match("supplementaries:wall_lantern",BlockStateTag.ofId("supplementaries:wall_lantern"))));
        rules.put("supplementaries:copper_lantern",CompiledMigrationSet.RuleEntry.direct(held.match("supplementaries:copper_lantern",BlockStateTag.ofId("supplementaries:copper_lantern"))));
        var combined=compiled(rules,Set.of());
        var snapshot=new CompatibilitySnapshot(Set.of(),Map.of(),Map.of(),Set.of(),Map.of("amendments:wall_lantern","amendments:wall_lantern"),
                Map.of("suppsquared:copper_lantern","amendments:suppsquared/copper_wall_lantern"));
        var plan=WallLanternMigration.prepare(chunk,combined,snapshot);assertTrue(plan.errors().isEmpty());
        assertEquals("suppsquared:copper_lantern",plan.replacements().get(0).getCompound("Lantern").getString("Name"));
        entity.putBoolean("IsRedstone",true);
        assertFalse(WallLanternMigration.prepare(chunk,combined,snapshot).errors().isEmpty());
    }
    @Test void newCamouflageCreatesModernEntitiesWithoutMutatingBeforeCommitAndRejectsConflicts() {
        var entity=CityPreservationTest.entity("minecraft:chest");
        var chunk=CityPreservationTest.chunk(entity,"dustrial_decor:padded_trapdoor");chunk.put("block_entities",new ListTag());
        var set=set("dustrial_decor:padded_trapdoor","framedblocks:framed_trapdoor",Map.of("camouflage_block","minecraft:white_wool"),Set.of("minecraft:white_wool"));
        var snapshot=new CompatibilitySnapshot(Set.of("framedblocks:framed_tile"),Map.of("framedblocks:framed_trapdoor","framedblocks:framed_tile"),Map.of());
        var before=chunk.copy();var plan=NewFrameCamouflageMigration.prepare(chunk,set,snapshot,-2,3);
        assertTrue(plan.errors().isEmpty());assertEquals(4096,plan.additions().size());assertEquals(before,chunk);
        var first=plan.additions().getFirst();assertEquals(-32,first.getInt("x"));assertEquals(48,first.getInt("z"));
        assertEquals("minecraft:white_wool",first.getCompound("camo").getCompound("state").getString("Name"));
        assertEquals("framedblocks:block",first.getCompound("camo").getString("type"));
        plan.commit(chunk);assertEquals(4096,chunk.getList("block_entities",10).size());
        assertFalse(NewFrameCamouflageMigration.prepare(chunk,set,snapshot,-2,3).errors().isEmpty());
        assertFalse(NewFrameCamouflageMigration.prepare(before,set,new CompatibilitySnapshot(Set.of(),Map.of(),Map.of()),-2,3).errors().isEmpty());
    }
    @Test void approvedRetiredEntitiesDisappearOnlyAfterAirPaletteAndItemsRetainUnrelatedStacks() {
        for(String id:List.of("thermal:machine_pulverizer","thermal:dynamo_stirling","cgm:workbench","tconstruct:scorched_tank","tconstruct:tinker_station")) {
            var entity=CityPreservationTest.entity(id);var live=CityPreservationTest.chunk(entity,"minecraft:stone");
            assertEquals(0,RetiredBlockEntityMigration.migrate(live));
            var removed=CityPreservationTest.chunk(entity,"minecraft:air");assertEquals(1,RetiredBlockEntityMigration.migrate(removed));
        }
        var root=new CompoundTag();var items=new ListTag();items.add(CityPreservationTest.item("thermal:machine_press",1,4));
        items.add(CityPreservationTest.item("minecraft:diamond",7,9));root.put("Items",items);
        assertEquals(1,ApprovedItemMigration.migrate(root,id->true,id->true).removed());
        assertEquals(9,root.getList("Items",10).getCompound(0).getInt("Slot"));
    }
    @Test void sparseCamouflageUsesPackedPositionsAndNegativeSectionHeight() {
        var chunk=CityPreservationTest.chunk(CityPreservationTest.entity("minecraft:chest"),"minecraft:air");
        chunk.put("block_entities",new ListTag());var section=chunk.getList("sections",10).getCompound(0);section.putByte("Y",(byte)-4);
        var states=section.getCompound("block_states");states.getList("palette",10).add(BlockStateTag.ofId("dustrial_decor:padded_trapdoor").toNbt());
        var data=new long[256];data[0]=1;data[255]=1L<<60;states.putLongArray("data",data);
        var set=set("dustrial_decor:padded_trapdoor","framedblocks:framed_trapdoor",Map.of("camouflage_block","minecraft:white_wool"),Set.of("minecraft:white_wool"));
        var snapshot=new CompatibilitySnapshot(Set.of("framedblocks:framed_tile"),Map.of("framedblocks:framed_trapdoor","framedblocks:framed_tile"),Map.of());
        var plan=NewFrameCamouflageMigration.prepare(chunk,set,snapshot,-2,3);
        assertTrue(plan.errors().isEmpty());assertEquals(2,plan.additions().size());
        assertEquals(-64,plan.additions().getFirst().getInt("y"));
        var last=plan.additions().getLast();assertEquals(-17,last.getInt("x"));assertEquals(-49,last.getInt("y"));assertEquals(63,last.getInt("z"));
    }
    @Test void crateCakeAndCoinItemsPreserveCountsSlotsAndPotionContents() {
        var root=new CompoundTag();var items=new ListTag();
        items.add(CityPreservationTest.item("thermal:sadiroot_block",9,3));items.add(CityPreservationTest.item("calemieconomy:coin_stack_gold",4,6));
        var cake=CityPreservationTest.item("thermal:potion_cake",1,8);var tag=new CompoundTag();tag.putString("Potion","minecraft:healing");tag.putInt("CustomPotionColor",123456);cake.put("tag",tag);items.add(cake);root.put("Items",items);
        assertEquals(3,ApprovedItemMigration.migrate(root,id->true,id->true).renamed());
        var converted=root.getList("Items",10);assertEquals("crimeadditions:sadiroot_block",converted.getCompound(0).getString("id"));
        assertEquals(9,converted.getCompound(0).getInt("count"));assertEquals(3,converted.getCompound(0).getInt("Slot"));
        assertEquals("ceconomy:gold_coin_stack",converted.getCompound(1).getString("id"));
        var potion=converted.getCompound(2).getCompound("components").getCompound("minecraft:potion_contents");
        assertEquals("minecraft:healing",potion.getString("potion"));assertEquals(123456,potion.getInt("custom_color"));
        var once=root.copy();assertFalse(ApprovedItemMigration.migrate(root,id->true,id->true).changed());assertEquals(once,root);
    }
    enum FacingAxis implements net.minecraft.util.StringRepresentable {UP_X,UP_Z,DOWN_X,DOWN_Z,NORTH_X,NORTH_Y,SOUTH_X,SOUTH_Y,EAST_Y,EAST_Z,WEST_Y,WEST_Z;
        public String getSerializedName(){return name().toLowerCase(java.util.Locale.ROOT);}}
    @Test void innerPrismMergesDirectionAndAxisWhileKeepingSlopesAndWater() throws Exception {
        var pack=CrimeAdditionsMigrationTest.pack("city_framed_inner_prism");
        var rules=pack.pack().rules().stream().filter(r->r.from().equals("framedblocks:framed_inner_prism")).toList();assertEquals(12,rules.size());
        var target=CityPreservationTest.metadata("framedblocks:framed_elevated_inner_prism",EnumProperty.create("facing_axis",FacingAxis.class),
                BooleanProperty.create("yslope"),BooleanProperty.create("solid"),BooleanProperty.create("glowing"),BlockStateProperties.WATERLOGGED);
        for(var rule:rules) {
            var props=new HashMap<String,Tag>();rule.when().forEach((k,v)->props.put(k,StringTag.valueOf(v)));
            props.put("yslope",StringTag.valueOf("true"));props.put("waterlogged",StringTag.valueOf("true"));
            var out=CompiledPropertyTransform.compile(rule.properties(),target).apply(BlockStateTag.of(rule.from(),props),target,null);
            assertEquals(rule.when().get("facing")+"_"+rule.when().get("axis"),out.propertyValue("facing_axis"));
            assertEquals("true",out.propertyValue("yslope"));assertEquals("true",out.propertyValue("waterlogged"));assertFalse(out.hasProperty("axis"));
        }
    }
    @Test void basketInventoryPreservesSlotsCooldownAndLootAndIsIdempotent() {
        var entity=CityPreservationTest.entity("farmersdelight:basket");
        entity.putInt("TransferCooldown",7);entity.putString("CustomName","\"City basket\"");
        var items=new ListTag();var item=new CompoundTag();item.putString("id","minecraft:diamond");
        item.putByte("Count",(byte)23);item.putByte("Slot",(byte)26);items.add(item);entity.put("Items",items);
        var chunk=CityPreservationTest.chunk(entity,"farmersdelight:wooden_basket");
        var snapshot=new CompatibilitySnapshot(Set.of(),Map.of(),Map.of(),Set.of("farmersdelight:basket"),
                Map.of("farmersdelight:wooden_basket","farmersdelight:basket"));
        assertTrue(AuxiliaryBlockEntityMigration.migrate(chunk,snapshot).changed());
        var converted=CityPreservationTest.get(chunk);var stack=converted.getList("Items",10).getCompound(0);
        assertEquals("farmersdelight:basket",converted.getString("id"));assertEquals(23,stack.getInt("count"));
        assertEquals(26,stack.getByte("Slot"));assertEquals(7,converted.getInt("TransferCooldown"));
        assertEquals(entity.getString("CustomName"),converted.getString("CustomName"));
        var before=chunk.copy();assertFalse(AuxiliaryBlockEntityMigration.migrate(chunk,snapshot).changed());assertEquals(before,chunk);
        var loot=CityPreservationTest.entity("farmersdelight:basket");loot.putString("LootTable","minecraft:chests/simple_dungeon");loot.putLong("LootTableSeed",42);
        var lootChunk=CityPreservationTest.chunk(loot,"farmersdelight:wooden_basket");
        AuxiliaryBlockEntityMigration.migrate(lootChunk,snapshot);assertEquals(loot,CityPreservationTest.get(lootChunk));
        var unavailable=CityPreservationTest.chunk(entity,"farmersdelight:wooden_basket");
        AuxiliaryBlockEntityMigration.migrate(unavailable,new CompatibilitySnapshot(Set.of(),Map.of(),Map.of()));
        assertEquals(entity,CityPreservationTest.get(unavailable));
    }
    @Test void basketAndPlanterPacksPreserveFacingAndExtendedState() throws Exception {
        var basket=CrimeAdditionsMigrationTest.pack("city_farmers_baskets").pack().rules().getFirst();
        var target=CityPreservationTest.metadata("farmersdelight:wooden_basket",BlockStateProperties.FACING);
        for(String facing:List.of("up","down","north","south","east","west")) {
            var state=BlockStateTag.of(basket.from(),Map.of("facing",StringTag.valueOf(facing)));
            assertEquals(facing,CompiledPropertyTransform.compile(basket.properties(),target).apply(state,target,null).propertyValue("facing"));
        }
        var planter=CrimeAdditionsMigrationTest.pack("city_rich_planters").pack().rules().getFirst();
        var planterTarget=CityPreservationTest.metadata("supplementaries:planter",BooleanProperty.create("extended"));
        for(String extended:List.of("true","false")) {
            var state=BlockStateTag.of(planter.from(),Map.of("extended",StringTag.valueOf(extended)));
            assertEquals(extended,CompiledPropertyTransform.compile(planter.properties(),planterTarget).apply(state,planterTarget,null).propertyValue("extended"));
        }
        var item=new CompoundTag();item.putString("id","farmersdelight:basket");item.putByte("Count",(byte)3);item.putByte("Slot",(byte)4);
        ApprovedItemMigration.migrate(item,id->true,id->true);assertEquals("farmersdelight:wooden_basket",item.getString("id"));
        assertEquals(3,item.getInt("count"));assertEquals(4,item.getByte("Slot"));
        var planterItem=new CompoundTag();planterItem.putString("id","supplementaries:planter_rich");planterItem.putByte("Count",(byte)15);
        ApprovedItemMigration.migrate(planterItem,id->true,id->true);assertEquals("supplementaries:planter",planterItem.getString("id"));assertEquals(15,planterItem.getInt("count"));
    }
    @Test void finalRetirementsKeepFluidsSeparateAndDeleteOnlyAcceptedPartBuilder() throws Exception {
        var pack=CrimeAdditionsMigrationTest.pack("city_remaining_tconstruct_retirements");
        assertEquals(6,pack.pack().rules().size());
        assertTrue(pack.pack().rules().stream().noneMatch(r->r.from().endsWith("_fluid")));
        var entity=CityPreservationTest.entity("tconstruct:part_builder");
        var original=CityPreservationTest.chunk(entity,"tconstruct:part_builder");assertEquals(0,RetiredBlockEntityMigration.migrate(original));
        var retired=CityPreservationTest.chunk(entity,"minecraft:air");assertEquals(1,RetiredBlockEntityMigration.migrate(retired));
        assertTrue(retired.getList("block_entities",10).isEmpty());
        var component=CityPreservationTest.entity("tconstruct:smeltery_component");
        assertEquals(1,RetiredBlockEntityMigration.migrate(CityPreservationTest.chunk(component,"minecraft:cobbled_deepslate")));
        assertEquals(0,RetiredBlockEntityMigration.migrate(CityPreservationTest.chunk(component,"tconstruct:seared_cobble")));
        var button=pack.pack().rules().stream().filter(r->r.from().equals("tconstruct:bloodshroom_button")).findFirst().orElseThrow();
        var target=CityPreservationTest.metadata("minecraft:crimson_button",BlockStateProperties.ATTACH_FACE,BlockStateProperties.HORIZONTAL_FACING,BlockStateProperties.POWERED);
        var state=BlockStateTag.of(button.from(),Map.of("face",StringTag.valueOf("ceiling"),"facing",StringTag.valueOf("west"),"powered",StringTag.valueOf("true")));
        var converted=CompiledPropertyTransform.compile(button.properties(),target).apply(state,target,null);
        assertEquals("ceiling",converted.propertyValue("face"));assertEquals("west",converted.propertyValue("facing"));assertEquals("true",converted.propertyValue("powered"));
        var bars=CrimeAdditionsMigrationTest.pack("city_gold_bars").pack().rules().getFirst();
        var barTarget=CityPreservationTest.metadata("supplementaries:gold_bars",BlockStateProperties.NORTH,BlockStateProperties.EAST,BlockStateProperties.SOUTH,BlockStateProperties.WEST,BlockStateProperties.WATERLOGGED);
        var barState=BlockStateTag.of(bars.from(),Map.of("north",StringTag.valueOf("true"),"east",StringTag.valueOf("false"),"south",StringTag.valueOf("true"),"west",StringTag.valueOf("false"),"waterlogged",StringTag.valueOf("true")));
        var barResult=CompiledPropertyTransform.compile(bars.properties(),barTarget).apply(barState,barTarget,null);
        for(String property:List.of("north","east","south","west","waterlogged"))assertEquals(barState.propertyValue(property),barResult.propertyValue(property));
    }
    @Test void purpleDyeLevelsAndAllCrystalOrientationsWaterloggingAndItemsArePreserved() throws Exception {
        var dye=CrimeAdditionsMigrationTest.pack("city_ender_slime_to_purple_dye").pack().rules().getFirst();
        assertEquals("tconstruct:ender_slime_fluid",dye.from());assertEquals("create_dragons_plus:purple_dye",dye.to());
        var dyeTarget=CityPreservationTest.metadata(dye.to(),BlockStateProperties.LEVEL);
        var fluidTransform=CompiledPropertyTransform.compile(dye.properties(),dyeTarget);
        for(int level=0;level<16;level++) {
            var out=fluidTransform.apply(BlockStateTag.of(dye.from(),Map.of("level",StringTag.valueOf(""+level))),dyeTarget,null);
            assertEquals(""+level,out.propertyValue("level"));assertEquals(dye.to(),out.id());
            assertEquals(out.toNbt(),fluidTransform.apply(out,dyeTarget,null).toNbt());
        }
        var rules=new ArrayList<>(CrimeAdditionsMigrationTest.pack("city_earth_crystals").pack().rules());
        rules.addAll(CrimeAdditionsMigrationTest.pack("city_ender_crystals").pack().rules());assertEquals(7,rules.size());
        for(var rule:rules) {
            if(rule.from().contains("cluster")||rule.from().endsWith("_bud")) {
                var target=CityPreservationTest.metadata(rule.to(),BlockStateProperties.FACING,BlockStateProperties.WATERLOGGED);
                var transform=CompiledPropertyTransform.compile(rule.properties(),target);
                for(String facing:List.of("up","down","north","south","east","west"))for(String waterlogged:List.of("true","false")) {
                    var out=transform.apply(BlockStateTag.of(rule.from(),Map.of("facing",StringTag.valueOf(facing),"waterlogged",StringTag.valueOf(waterlogged))),target,null);
                    assertEquals(facing,out.propertyValue("facing"));assertEquals(waterlogged,out.propertyValue("waterlogged"));
                    assertEquals(rule.to(),out.id());
                }
            }
            var item=new CompoundTag();item.putString("id",rule.from());item.putByte("Count",(byte)17);item.putByte("Slot",(byte)9);
            ApprovedItemMigration.migrate(item,id->true,id->true);assertEquals(rule.to(),item.getString("id"));
            assertEquals(17,item.getInt("count"));assertEquals(9,item.getByte("Slot"));
            var once=item.copy();assertFalse(ApprovedItemMigration.migrate(item,id->true,id->true).changed());assertEquals(once,item);
            var unavailable=new CompoundTag();unavailable.putString("id",rule.from());unavailable.putByte("Count",(byte)17);
            var original=unavailable.copy();ApprovedItemMigration.migrate(unavailable,id->false,id->true);assertEquals(original,unavailable);
        }
    }
    @Test void sewageRuleRemainsRestrictedToItsApprovedFluid() throws Exception {
        var pack=CrimeAdditionsMigrationTest.pack("crimeadditions_resources_and_sewage");
        var sewage=pack.pack().rules().stream().filter(r->r.to().equals("crimeadditions:sewage")).toList();
        assertEquals(1,sewage.size());assertEquals("tconstruct:earth_slime_fluid",sewage.getFirst().from());
        var fluidPack=CrimeAdditionsMigrationTest.pack("city_deepslate_and_legacy_fluids");
        assertTrue(fluidPack.pack().rules().stream().noneMatch(r->r.from().startsWith("tconstruct:")));
    }
    @Test void movedBannerPatternsAndHangingPotContentsUseModernSchemas() {
        var banner=CityPreservationTest.entity("supplementaries:ceiling_banner");var patterns=new ListTag();var pattern=new CompoundTag();
        pattern.putString("Pattern","bs");pattern.putInt("Color",14);patterns.add(pattern);banner.put("Patterns",patterns);
        var converted=AmendmentsDecorMigration.convert(banner,null);
        assertEquals("minecraft:stripe_bottom",converted.getList("patterns",10).getCompound(0).getString("pattern"));
        assertEquals("red",converted.getList("patterns",10).getCompound(0).getString("color"));
        assertEquals(1,banner.getList("Patterns",10).size());assertFalse(banner.contains("patterns"));
        var pot=CityPreservationTest.entity("supplementaries:hanging_flower_pot");pot.put("Pot",BlockStateTag.ofId("minecraft:potted_dandelion").toNbt());
        var newPot=AmendmentsDecorMigration.convert(pot,null);
        assertEquals("minecraft:potted_dandelion",newPot.getCompound("Mimic").getString("Name"));assertFalse(pot.contains("Mimic"));
    }
}
