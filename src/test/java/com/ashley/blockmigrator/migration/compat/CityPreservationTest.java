package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.TestSupport;
import com.ashley.blockmigrator.migration.compile.MigrationPackCompiler;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import com.ashley.blockmigrator.migration.compile.TargetStateMetadata;
import com.ashley.blockmigrator.migration.compile.CompiledPropertyTransform;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CityPreservationTest {
    @BeforeAll static void bootstrap() { TestSupport.ensureBootstrapped(); }

    static CompoundTag entity(String id) {
        var e=new CompoundTag(); e.putString("id",id);
        e.putInt("x",0);e.putInt("y",0);e.putInt("z",0);return e;
    }
    static CompoundTag item(String id, int count, int slot) {
        var e=new CompoundTag();e.putString("id",id);e.putByte("Count",(byte)count);e.putInt("Slot",slot);return e;
    }
    static CompoundTag chunk(CompoundTag entity,String block) {
        var c=new CompoundTag();var es=new ListTag();es.add(entity);c.put("block_entities",es);
        var palette=new ListTag();palette.add(BlockStateTag.ofId(block).toNbt());
        var bs=new CompoundTag();bs.put("palette",palette);
        var section=new CompoundTag();section.putByte("Y",(byte)0);section.put("block_states",bs);
        var sections=new ListTag();sections.add(section);c.put("sections",sections);return c;
    }
    static CompoundTag get(CompoundTag c) {return c.getList("block_entities",10).getCompound(0);}
    static CompatibilitySnapshot target(String block,String entity) {
        return new CompatibilitySnapshot(Set.of(),Map.of(),Map.of(),Set.of(entity),Map.of(block,entity));
    }

    // Property contract inspected in supplied FramedGateBlock and coffee-table state resources.
    static TargetStateMetadata metadata(String id, net.minecraft.world.level.block.state.properties.Property<?>... properties) throws Exception {
        // Test-only metadata: do not add fake blocks to Minecraft's frozen runtime registry.
        var ctor=TargetStateMetadata.class.getDeclaredConstructor(String.class,Block.class,BlockState.class,Map.class);
        ctor.setAccessible(true);
        var map=new java.util.HashMap<String,net.minecraft.world.level.block.state.properties.Property<?>>();
        for(var p:properties) map.put(p.getName(),p);
        return ctor.newInstance(id,net.minecraft.world.level.block.Blocks.AIR,
                net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),map);
    }

    @Test void gateRenamePreservesAllFacingHingeOpenPoweredCombinationsWithoutAddingHalf() throws Exception {
        var target=metadata("framedblocks:framed_gate",BlockStateProperties.HORIZONTAL_FACING,BlockStateProperties.DOOR_HINGE,
                BlockStateProperties.OPEN,BlockStateProperties.POWERED,BooleanProperty.create("solid"));
        for(String facing:List.of("north","east","south","west")) for(String hinge:List.of("left","right"))
            for(String open:List.of("false","true")) for(String power:List.of("false","true")) {
                var state=BlockStateTag.of("framedblocks:framed_gate_door",Map.of("facing",StringTag.valueOf(facing),
                        "hinge",StringTag.valueOf(hinge),"open",StringTag.valueOf(open),"powered",StringTag.valueOf(power)));
                var out=CompiledPropertyTransform.compile(null,target).apply(state,target,null);
                assertEquals(facing,out.propertyValue("facing"));assertEquals(hinge,out.propertyValue("hinge"));
                assertEquals(open,out.propertyValue("open"));assertEquals(power,out.propertyValue("powered"));assertFalse(out.hasProperty("half"));
            }
    }

    @Test void coffeeTableRenameKeepsAllConnectionCombinationsHeightAndWaterlogging() throws Exception {
        var target=metadata("nfm:diorite_coffee_table",BlockStateProperties.NORTH,BlockStateProperties.EAST,BlockStateProperties.SOUTH,
                BlockStateProperties.WEST,BlockStateProperties.WATERLOGGED,BooleanProperty.create("tall"));
        var keys=List.of("north","east","south","west","tall","waterlogged");
        for(int mask=0;mask<64;mask++) {
            var props=new java.util.HashMap<String,net.minecraft.nbt.Tag>();
            for(int i=0;i<6;i++) props.put(keys.get(i),StringTag.valueOf(Boolean.toString((mask&(1<<i))!=0)));
            var out=CompiledPropertyTransform.compile(null,target).apply(BlockStateTag.of("cfm:diorite_coffee_table",props),target,null);
            assertEquals(props,out.toNbt().getCompound("Properties").getAllKeys().stream().collect(java.util.stream.Collectors.toMap(k->k,k->out.toNbt().getCompound("Properties").get(k))));
        }
    }

    @Test void cabinetPreservesLastSlotCountNameLockAndLootTableAndReloadIsNoOp() {
        var e=entity("cfm:cabinet");var items=new ListTag();var diamond=item("minecraft:diamond",37,17);
        var tag=new CompoundTag();var display=new CompoundTag();display.putString("Name","{\"text\":\"Evidence\"}");
        tag.put("display",display);diamond.put("tag",tag);items.add(diamond);e.put("Items",items);
        e.putString("Lock","city-key");e.putString("CustomName","{\"text\":\"Office\"}");e.putString("LootTable","city:office");
        var c=chunk(e,"nfm:diorite_cabinet");var snap=target("nfm:diorite_cabinet","cfm:cabinet");
        assertTrue(AuxiliaryBlockEntityMigration.migrate(c,snap).changed());
        var out=get(c);var stack=out.getList("Items",10).getCompound(0);
        assertEquals(17,stack.getInt("Slot"));assertEquals(37,stack.getInt("count"));
        assertEquals("minecraft:diamond",stack.getString("id"));
        assertTrue(stack.getCompound("components").getString("minecraft:custom_name").contains("Evidence"));
        assertEquals(e.getString("Lock"),out.getString("Lock"));assertEquals(e.getString("CustomName"),out.getString("CustomName"));
        assertEquals(e.getString("LootTable"),out.getString("LootTable"));
        var before=c.copy();assertFalse(AuxiliaryBlockEntityMigration.migrate(c,snap).changed());assertEquals(before,c);
    }

    @Test void kegPreservesFluidProgressBeerTypeAndAllIngredientSlots() {
        var e=entity("alcocraft:keg_entity");e.putInt("water",24);e.putInt("beer",16);e.putInt("beerType",9);
        e.putInt("gem_cutting_station.progress",777);var inv=new CompoundTag();var items=new ListTag();
        items.add(item("alcocraft:hop",4,0));items.add(item("alcocraft:dry_seeds",8,1));
        items.add(item("minecraft:wheat",12,2));items.add(item("minecraft:sugar",16,3));inv.put("Items",items);inv.putInt("Size",4);e.put("inventory",inv);
        var c=chunk(e,"alcocraftplus:keg");var snap=target("alcocraftplus:keg","alcocraftplus:keg_entity");
        assertTrue(AuxiliaryBlockEntityMigration.migrate(c,snap).changed());var out=get(c);
        assertEquals("alcocraftplus:keg_entity",out.getString("id"));assertEquals(24,out.getInt("waterLevel"));
        assertEquals(16,out.getInt("beerLevel"));assertEquals(9,out.getInt("beerType"));assertEquals(777,out.getInt("progress"));
        var converted=out.getList("Items",10);assertEquals(4,converted.size());
        assertEquals("alcocraftplus:hop",converted.getCompound(0).getString("id"));
        assertEquals("alcocraftplus:dry_seeds",converted.getCompound(1).getString("id"));
        for(int i=0;i<4;i++){assertEquals(i,converted.getCompound(i).getInt("Slot"));assertEquals((i+1)*4,converted.getCompound(i).getInt("count"));}
        assertFalse(AuxiliaryBlockEntityMigration.migrate(c,snap).changed());
    }

    @Test void missingKegTargetDoesNotPartiallyCommitInventoryConversion() {
        var e=entity("alcocraft:keg_entity");e.putInt("water",32);
        var c=chunk(e,"alcocraftplus:keg");var before=c.copy();
        var out=AuxiliaryBlockEntityMigration.migrate(c,new CompatibilitySnapshot(Set.of(),Map.of(),Map.of()));
        assertEquals(before,c);assertFalse(out.changed());assertFalse(out.warnings().isEmpty());
    }

    @Test void modernKegValuesWinOverLegacyBackups() {
        var e=entity("alcocraft:keg_entity");e.putInt("water",32);e.putInt("waterLevel",4);e.putInt("progress",5);
        e.putInt("gem_cutting_station.progress",99);e.put("Items",new ListTag());
        var c=chunk(e,"alcocraftplus:keg");AuxiliaryBlockEntityMigration.migrate(c,target("alcocraftplus:keg","alcocraftplus:keg_entity"));
        assertEquals(4,get(c).getInt("waterLevel"));assertEquals(5,get(c).getInt("progress"));assertTrue(get(c).getList("Items",10).isEmpty());
    }

    @Test void wallLanternVariantLossIsReportedNotClaimedAsConvertedEntity() {
        var e=entity("supplementaries:wall_lantern");e.put("Lantern",BlockStateTag.ofId("chipped:lantern_3").toNbt());e.putBoolean("IsRedstone",true);
        var c=chunk(e,"supplementaries:sconce_wall");var before=c.copy();
        var out=AuxiliaryBlockEntityMigration.migrate(c,new CompatibilitySnapshot(Set.of(),Map.of(),Map.of()));
        assertFalse(out.changed());assertEquals(before,c);
        assertTrue(out.warnings().getFirst().contains("chipped:lantern_3"));assertTrue(out.warnings().getFirst().contains("IsRedstone"));
    }

    @Test void renamedFrameSelectsEntityForTargetBeforePaletteCommitAndKeepsCamoFlags() {
        var pack=MigrationPackSchema.parse("test","""
          {"format_version":1,"id":"city_fixture","version":1,"rules":[
          {"from":"framedblocks:old_gate_fixture","to":"minecraft:stone","migration_class":"SAFE_AUTO"}]}
          """);
        var compiled=MigrationPackCompiler.compile(List.of(pack.pack()),Set.of(),10);assertTrue(compiled.errors().isEmpty());
        var e=entity("framedblocks:obsolete_tile");e.put("camo_state",BlockStateTag.ofId("minecraft:light_gray_stained_glass").toNbt());
        e.putBoolean("glowing",true);e.putBoolean("reinforced",true);e.putBoolean("intangible",true);
        var c=chunk(e,"framedblocks:old_gate_fixture");
        var snap=new CompatibilitySnapshot(Set.of("framedblocks:framed_tile"),Map.of("minecraft:stone","framedblocks:framed_tile"),Map.of());
        var plan=FramedBlocksMigration.prepare(c,compiled.set(),snap,"minecraft:overworld",0,0);
        assertTrue(plan.changed());assertTrue(plan.warnings().isEmpty());plan.commit(c);
        assertEquals("framedblocks:framed_tile",get(c).getString("id"));
        assertEquals("minecraft:light_gray_stained_glass",get(c).getCompound("camo").getCompound("state").getString("Name"));
        assertTrue(get(c).getBoolean("glowing"));assertTrue(get(c).getBoolean("reinforced"));assertTrue(get(c).getBoolean("intangible"));
        assertEquals("framedblocks:old_gate_fixture",c.getList("sections",10).getCompound(0).getCompound("block_states").getList("palette",10).getCompound(0).getString("Name"));
    }
}
