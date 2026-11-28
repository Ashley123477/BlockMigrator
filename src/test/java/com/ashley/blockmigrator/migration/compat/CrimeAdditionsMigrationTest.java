package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.TestSupport;
import com.ashley.blockmigrator.migration.compile.*;
import com.ashley.blockmigrator.migration.pack.*;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class CrimeAdditionsMigrationTest {
    @BeforeAll static void setup() { TestSupport.ensureBootstrapped(); }
    static MigrationPackSchema.LoadedPack pack(String name) throws Exception {
        try(var in=CrimeAdditionsMigrationTest.class.getResourceAsStream("/migrations/"+name+".json")) {
            assertNotNull(in);var parsed=MigrationPackSchema.parse(new InputStreamReader(in,StandardCharsets.UTF_8),name);
            assertFalse(parsed.isError());return parsed.pack();
        }
    }
    @Test void approvedCarRetirementCoversEntireLegacyNamespaceWithoutCarDependency() throws Exception {
        var loaded=pack("approved_car_retirements");
        assertEquals(103,loaded.pack().rules().size());
        assertTrue(loaded.pack().requiredMods().isEmpty());
        var result=MigrationPackCompiler.compile(List.of(loaded),Set.of(),0);
        assertTrue(result.errors().isEmpty(),result.errors().toString());
        for(var rule:loaded.pack().rules()) {
            assertTrue(rule.from().startsWith("car:"));
            assertEquals("minecraft:air",result.set().match(rule.from(),BlockStateTag.ofId(rule.from())).targetId());
        }
        assertFalse(loaded.pack().rules().stream().anyMatch(r->r.from().startsWith("car:gas_station")));
    }
    @Test void carGasPumpUsesOneNiftyBaseAndArchivesItsEntireLegacyEntity() throws Exception {
        var p=pack("car_gas_pumps_to_nifty");assertEquals(2,p.pack().rules().size());
        assertEquals("nifty:gas_pump",p.pack().rules().get(0).to());
        assertEquals("minecraft:air",p.pack().rules().get(1).to());
        var absent=MigrationPackCompiler.compile(List.of(p),Set.of(),0);
        assertFalse(absent.anyPackUsable());assertNull(absent.set().match("car:gas_station_top",BlockStateTag.ofId("car:gas_station_top")));
        var metadata=CityPreservationTest.metadata("nifty:gas_pump",BlockStateProperties.HORIZONTAL_FACING);
        var transform=CompiledPropertyTransform.compile(p.pack().rules().get(0).properties(),metadata);
        for(String facing:List.of("north","east","south","west")) {
            var old=BlockStateTag.of("car:gas_station",Map.of("facing",StringTag.valueOf(facing)));
            var out=transform.apply(old,metadata,null);assertEquals(facing,out.propertyValue("facing"));assertEquals("nifty:gas_pump",out.id());
        }
        var old=CityPreservationTest.entity("car:gas_station");old.putInt("Fuel",16000);
        old.put("Items",new ListTag());old.putString("Owner","Original owner");var original=old.copy();
        var chunk=CityPreservationTest.chunk(old,"nifty:gas_pump");
        var outcome=AuxiliaryBlockEntityMigration.migrate(chunk,CityPreservationTest.target("nifty:gas_pump","nifty:gas_pump"));
        assertTrue(outcome.changed());var saved=CityPreservationTest.get(chunk);assertEquals("nifty:gas_pump",saved.getString("id"));
        assertEquals(original,saved.getCompound("NeoForgeData").getCompound("blockmigrator:legacy_gas_pump"));
        assertEquals(original,old);assertFalse(saved.contains("Fuel"));assertFalse(saved.contains("Items"));
        assertFalse(AuxiliaryBlockEntityMigration.migrate(chunk,CityPreservationTest.target("nifty:gas_pump","nifty:gas_pump")).changed());
        assertEquals(0,RetiredBlockEntityMigration.migrate(chunk));assertEquals(original,saved.getCompound("NeoForgeData").getCompound("blockmigrator:legacy_gas_pump"));
    }
    @Test void carItemsAreRemovedFromContainersWithoutMovingOtherSlots() {
        var entity=CityPreservationTest.entity("minecraft:chest");var items=new ListTag();
        items.add(CityPreservationTest.item("car:guard_rail",9,2));
        var diamond=CityPreservationTest.item("minecraft:diamond",4,18);items.add(diamond.copy());
        entity.put("Items",items);entity.put("StackForSale",CityPreservationTest.item("car:engine",1,0));
        var chunk=CityPreservationTest.chunk(entity,"minecraft:chest");
        assertEquals(2,RetiredBlockEntityMigration.migrate(chunk));
        var saved=CityPreservationTest.get(chunk).getList("Items",10);
        assertEquals(1,saved.size());assertEquals(diamond,saved.getCompound(0));
        assertTrue(CityPreservationTest.get(chunk).getCompound("StackForSale").isEmpty());
        assertEquals(0,RetiredBlockEntityMigration.migrate(chunk));
    }
    @Test void sixVerifiedOresUseExactTargetsWithoutDuplicateSources() throws Exception {
        var all=new ArrayList<>(pack("crimeadditions_resources_and_sewage").pack().rules());
        all.addAll(pack("remaining_recovery_1_0_5_nifty").pack().rules());
        assertEquals(7,all.stream().map(r->r.from()).distinct().count());
        for(String ore:List.of("apatite","niter","sulfur")) for(String host:List.of("","deepslate_")) {
            String old="thermal:"+host+ore+"_ore";
            var r=all.stream().filter(x->x.from().equals(old)).findFirst().orElseThrow();
            assertEquals("crimeadditions:"+host+ore+"_ore",r.to());
        }
        assertFalse(all.stream().anyMatch(r->r.from().equals("tconstruct:venom")||r.from().equals("thermal:machine_insolator")));
    }
    @Test void sourceFlowingAndFallingLiquidLevelsRoundTripAndAreIdempotent() throws Exception {
        var r=pack("crimeadditions_resources_and_sewage").pack().rules().stream().filter(x->x.from().equals("tconstruct:earth_slime_fluid")).findFirst().orElseThrow();
        var ctor=TargetStateMetadata.class.getDeclaredConstructor(String.class,Block.class,BlockState.class,Map.class);
        ctor.setAccessible(true);
        var target=ctor.newInstance(r.to(),Blocks.WATER,Blocks.WATER.defaultBlockState(),Map.of("level",BlockStateProperties.LEVEL));
        var transform=CompiledPropertyTransform.compile(r.properties(),target);
        for(int level=0;level<16;level++) {
            var old=BlockStateTag.of(r.from(),Map.of("level",StringTag.valueOf(Integer.toString(level))));
            var out=transform.apply(old,target,null);
            assertEquals(r.to(),out.id());assertEquals(Integer.toString(level),out.propertyValue("level"));
            assertEquals(out.toNbt(),transform.apply(out,target,null).toNbt());
        }
    }
    @Test void absentModOrTargetCannotCompileDestructiveResourceRules() throws Exception {
        var p=pack("crimeadditions_resources_and_sewage");
        var absent=MigrationPackCompiler.compile(List.of(p),Set.of(),10);
        assertFalse(absent.anyPackUsable());assertFalse(absent.warnings().isEmpty());
        var missingRegistry=MigrationPackCompiler.compile(List.of(p),Set.of("crimeadditions"),10);
        assertFalse(missingRegistry.anyPackUsable());assertFalse(missingRegistry.errors().isEmpty());
        assertNull(missingRegistry.set().match("tconstruct:earth_slime_fluid",BlockStateTag.ofId("tconstruct:earth_slime_fluid")));
    }
    @Test void everyRetirementCompilesToAirAndSecondPassIsNoOp() throws Exception {
        var p=pack("approved_retirements");var result=MigrationPackCompiler.compile(List.of(p),Set.of(),10);
        assertTrue(result.errors().isEmpty(),result.errors().toString());
        for(var r:p.pack().rules()) {
            assertEquals("minecraft:air",result.set().match(r.from(),BlockStateTag.ofId(r.from())).targetId());
        }
        assertNull(result.set().match("minecraft:air",BlockStateTag.ofId("minecraft:air")));
        assertFalse(p.pack().rules().stream().anyMatch(r->r.from().equals("biggerreactors:uranium_ore")));
    }
    @Test void retiredEntityRemovalIsGuardedByAirAndKeepsUnrelatedData() {
        for(String id:List.of("ashleyscrimeadditions:reaction_block","waterframes:frame","buddycards:card_display","biggerreactors:reactor_terminal")) {
            var e=CityPreservationTest.entity(id);var c=CityPreservationTest.chunk(e,"minecraft:stone");
            assertEquals(0,RetiredBlockEntityMigration.migrate(c));assertEquals(e,CityPreservationTest.get(c));
            c=CityPreservationTest.chunk(e,"minecraft:air");
            assertEquals(1,RetiredBlockEntityMigration.migrate(c));assertTrue(c.getList("block_entities",10).isEmpty());
            assertEquals(0,RetiredBlockEntityMigration.migrate(c));
        }
        var car=CityPreservationTest.entity("car:gas_station");
        car.putInt("Fuel",1234);
        var carChunk=CityPreservationTest.chunk(car,"car:gas_station");
        assertEquals(0,RetiredBlockEntityMigration.migrate(carChunk));
        assertEquals(car,CityPreservationTest.get(carChunk));
        carChunk=CityPreservationTest.chunk(car,"minecraft:air");
        assertEquals(1,RetiredBlockEntityMigration.migrate(carChunk));
        assertTrue(carChunk.getList("block_entities",10).isEmpty());
        var c=CityPreservationTest.chunk(CityPreservationTest.entity("minecraft:chest"),"minecraft:air");
        assertEquals(0,RetiredBlockEntityMigration.migrate(c));
    }
    @Test void bankBalanceInventoryAndSecurityAreConvertedWithoutMutatingBackup() {
        var e=CityPreservationTest.entity("calemieconomy:bank");var currency=new CompoundTag();currency.putLong("Amount",500000);
        e.put("Currency",currency);var sec=new CompoundTag();sec.putString("OwnerName","Ashley");e.put("Security",sec);
        var items=new ListTag();items.add(CityPreservationTest.item("minecraft:diamond",17,1));e.put("Items",items);
        var before=e.copy();var warnings=new ArrayList<String>();EconomyInfrastructureMigration.convert(e,null,warnings);
        assertEquals(500000,e.getLong("Currency"));assertEquals(before,e.getCompound("blockmigrator:legacy_economy"));
        assertEquals(17,e.getCompound("Inventory").getList("Items",10).getCompound(0).getInt("count"));
        assertEquals(2,e.getCompound("Inventory").getInt("Size"));assertEquals(sec,e.getCompound("Security"));assertFalse(warnings.isEmpty());
        var c=CityPreservationTest.chunk(e,"ceconomy:bank");var snap=CityPreservationTest.target("ceconomy:bank","ceconomy:bank");
        var copy=c.copy();assertFalse(AuxiliaryBlockEntityMigration.migrate(c,snap).changed());assertEquals(copy,c);
    }
    @Test void cableCopiesNestedOwnershipToTargetRootAndRetainsBackup() {
        var e=CityPreservationTest.entity("calemieconomy:currency_network_cable");var sec=new CompoundTag();
        var uuid=UUID.randomUUID();sec.putUUID("OwnerID",uuid);sec.putString("OwnerName","Ashley");e.put("Security",sec);
        EconomyInfrastructureMigration.convert(e,null,new ArrayList<>());assertEquals(uuid,e.getUUID("OwnerID"));
        assertEquals("Ashley",e.getString("OwnerName"));assertEquals(sec,e.getCompound("blockmigrator:legacy_economy").getCompound("Security"));
    }
    @Test void mechanicalPipeKeepsDirectionOrderAndDisconnectWinsOverExtraction() {
        var e=CityPreservationTest.entity("pipez:fluid_pipe");e.putByteArray("ExtractingSides",new byte[]{1,1,0,0,0,0});
        e.putByteArray("DisconnectedSides",new byte[]{0,1,0,0,0,0});var upgrade=new ListTag();
        upgrade.add(CityPreservationTest.item("pipez:advanced_upgrade",1,0));e.put("Upgrades",upgrade);
        var before=e.copy();PipezMigration.convert(e,new ArrayList<>());
        assertArrayEquals(new int[]{2,3,0,0,0,0},e.getIntArray("connection"));assertEquals(before,e.getCompound("blockmigrator:legacy_pipez"));
        var c=CityPreservationTest.chunk(e,"mekanism:advanced_mechanical_pipe");var copy=c.copy();
        assertFalse(AuxiliaryBlockEntityMigration.migrate(c,CityPreservationTest.target("mekanism:advanced_mechanical_pipe","mekanism:advanced_mechanical_pipe")).changed());assertEquals(copy,c);
        var invalid=before.copy();invalid.getList("Upgrades",10).getCompound(0).put("tag",new CompoundTag());
        assertThrows(IllegalArgumentException.class,()->PipezMigration.validate(invalid));
    }
    @Test void unsupportedPipeSchemaAbortsWholeChunkBeforeAnyPaletteOrEntityMutation() {
        var parsed=MigrationPackSchema.parse("fixture","""
            {"format_version":1,"id":"fixture","version":1,
             "rules":[{"from":"pipez:fluid_pipe","to":"minecraft:stone"}]}
            """);
        var set=MigrationPackCompiler.compile(List.of(parsed.pack()),Set.of(),10).set();
        var entity=CityPreservationTest.entity("pipez:fluid_pipe");
        entity.putByteArray("ExtractingSides",new byte[]{1,0,0});
        entity.putByteArray("DisconnectedSides",new byte[]{0,0,0,0,0,0});
        var chunk=CityPreservationTest.chunk(entity,"pipez:fluid_pipe");var before=chunk.copy();
        var snapshot=CityPreservationTest.target("minecraft:stone","mekanism:advanced_mechanical_pipe");
        var result=ChunkMigration.migrateChunk("minecraft:overworld",0,0,chunk,set,
                new com.ashley.blockmigrator.migration.MigrationStatistics(),null,null,false,snapshot);
        assertTrue(result.aborted());assertFalse(result.changed());assertEquals(before,chunk);
        assertTrue(result.errors().stream().anyMatch(s->s.contains("six saved sides")));
    }
}
