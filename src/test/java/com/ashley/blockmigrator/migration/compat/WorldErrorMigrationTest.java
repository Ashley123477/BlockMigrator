package com.ashley.blockmigrator.migration.compat;

import static org.junit.jupiter.api.Assertions.*;
import com.ashley.blockmigrator.TestSupport;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.RegistryAccess;
import org.junit.jupiter.api.*;

class WorldErrorMigrationTest {
    @BeforeAll static void bootstrap(){TestSupport.ensureBootstrapped();}
    @Test void oldEmptySlotsUseNativeOptionalEncodingAndRealUnknownStacksStayIntact() throws Exception {
        var root=TagParser.parseTag("{Filter:{id:'minecraft:air',Count:0b},Items:[{id:'minecraft:air',Count:0b,Slot:4b},{id:'missing:valuable',Count:7b,Slot:8b}],HandItems:[{id:'minecraft:air',Count:0b},{}],block_state:{Name:'minecraft:air'},'blockmigrator:legacy_economy':{Items:[{id:'minecraft:air',Count:0b}]}}");
        assertEquals(3,EmptyItemStackMigration.migrate(root));
        assertEquals(new CompoundTag(),root.getCompound("Filter"));
        assertTrue(ItemStack.parseOptional(RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY),root.getCompound("Filter")).isEmpty());
        assertEquals(1,root.getList("Items",10).size());
        assertEquals("missing:valuable",root.getList("Items",10).getCompound(0).getString("id"));
        assertEquals(7,root.getList("Items",10).getCompound(0).getInt("Count"));
        assertEquals(2,root.getList("HandItems",10).size());
        assertEquals("minecraft:air",root.getCompound("block_state").getString("Name"));
        assertFalse(root.getCompound("blockmigrator:legacy_economy").getList("Items",10).isEmpty());
        assertEquals(0,EmptyItemStackMigration.migrate(root));
    }
    @Test void oldTradingPostEmptySaleAndEmptyStockDoNotBecomeInvalidAirItems() throws Exception {
        var post=TagParser.parseTag("{id:'calemieconomy:trading_post',StackForSale:{id:'minecraft:air',Count:0b},Items:[{Slot:2b,id:'minecraft:air',Count:0b}]}");
        TradingPostMigration.convert(post);
        assertTrue(post.getCompound("TradeStack").isEmpty());
        assertTrue(post.getCompound("Inventory").getList("Items",10).isEmpty());
    }
    @Test void emptyStackCleanupPreservesFluidAndOtherNonItemSchemas() throws Exception {
        var data=TagParser.parseTag("{fluid:{id:'moonlight:empty',count:0},other_fluid:{id:'minecraft:water',count:0},Filter:{id:'minecraft:diamond',count:0}}");
        var fluid=data.getCompound("fluid").copy();var water=data.getCompound("other_fluid").copy();
        assertEquals(1,EmptyItemStackMigration.migrate(data));
        assertEquals(fluid,data.getCompound("fluid"));assertEquals(water,data.getCompound("other_fluid"));assertTrue(data.getCompound("Filter").isEmpty());
    }
    @Test void bankSwapsLegacyWalletAndCoinSlotsWithoutChangingMoneyOrStock() throws Exception {
        var bank=TagParser.parseTag("{id:'calemieconomy:bank',Currency:{Amount:123456789012L},OnlyBank:1b,TransactionAmount:10000L,Security:{OwnerName:'Calemi'},Items:[{Slot:0b,id:'calemieconomy:coin_gold',Count:19b},{Slot:1b,id:'calemieconomy:wallet',Count:1b,tag:{Currency:{Amount:777L}}}]}");
        var original=bank.copy();
        var warnings=new ArrayList<String>(); EconomyInfrastructureMigration.convert(bank,null,warnings);
        ApprovedItemMigration.migrate(bank,id->true,id->true);
        assertEquals(123456789012L,bank.getLong("Currency"));
        assertTrue(warnings.isEmpty(),warnings.toString());
        var items=bank.getCompound("Inventory").getList("Items",10);
        assertEquals(1,items.getCompound(0).getInt("Slot")); assertEquals(19,items.getCompound(0).getInt("count"));
        assertEquals(0,items.getCompound(1).getInt("Slot")); assertEquals(777L,items.getCompound(1).getCompound("components").getLong("ceconomy:wallet_currency"));
        assertEquals(10000L,bank.getCompound("blockmigrator:legacy_economy").getLong("TransactionAmount"));
        assertEquals(original,bank.getCompound("blockmigrator:legacy_economy"));
        var before=bank.getCompound("Inventory").copy();EconomyOwnerMigration.convert(bank);assertEquals(before,bank.getCompound("Inventory"));
    }
    @Test void verifiedOwnersAreNativeAndExistingOrUnknownOwnersAreNeverReassigned() throws Exception {
        var post=TagParser.parseTag("{id:'ceconomy:trading_post',OwnerName:'Calemi'}");
        assertTrue(EconomyOwnerMigration.convert(post));
        var expected=UUID.fromString("bd05f849-400d-4227-b298-35d059b24dfa");
        assertEquals(expected,post.getUUID("OwnerID"));assertEquals(expected,post.getCompound("Security").getUUID("OwnerID"));
        assertFalse(EconomyOwnerMigration.convert(post));
        var existing=UUID.randomUUID();post.putUUID("OwnerID",existing);EconomyOwnerMigration.convert(post);assertEquals(existing,post.getUUID("OwnerID"));
        var unknown=TagParser.parseTag("{id:'ceconomy:bank',Security:{OwnerName:'unknown_account'}}");var original=unknown.copy();
        assertFalse(EconomyOwnerMigration.convert(unknown));assertEquals(original,unknown);
    }
    @Test void alreadyConvertedBankRepairsOnlyTheProvenInverseLayout() throws Exception {
        var bank=TagParser.parseTag("{id:'ceconomy:bank',Currency:987L,Inventory:{Size:2,Items:[{Slot:0b,id:'ceconomy:gold_coin',count:9},{Slot:1b,id:'ceconomy:wallet',count:1,components:{'ceconomy:wallet_currency':777L}}]}}");
        assertTrue(EconomyInfrastructureMigration.repairReversedBankSlots(bank));
        assertEquals(987L,bank.getLong("Currency"));var stock=bank.getCompound("Inventory").getList("Items",10);
        assertEquals(1,stock.getCompound(0).getInt("Slot"));assertEquals(0,stock.getCompound(1).getInt("Slot"));assertEquals(9,stock.getCompound(0).getInt("count"));
        assertFalse(EconomyInfrastructureMigration.repairReversedBankSlots(bank));
        stock.getCompound(0).putByte("Slot",(byte)0);var original=bank.copy();
        assertFalse(EconomyInfrastructureMigration.repairReversedBankSlots(bank));assertEquals(original,bank);
    }
    @Test void emptyLegacyGobletGetsModernSoftFluidSchemaWithoutMappingOtherFluids() throws Exception {
        var goblet=TagParser.parseTag("{id:'supplementaries:goblet',x:0,y:0,z:0,FluidHolder:{Fluid:'minecraft:empty',Count:0,CachedColor:0}}");
        var chunk=CityPreservationTest.chunk(goblet,"supplementaries:goblet");
        var snapshot=new CompatibilitySnapshot(Set.of(),Map.of(),Map.of(),Set.of("supplementaries:goblet"),Map.of());
        assertTrue(AuxiliaryBlockEntityMigration.migrate(chunk,snapshot).changed());
        var holder=chunk.getList("block_entities",10).getCompound(0).getCompound("fluid");
        assertEquals("moonlight:empty",holder.getString("id"));assertEquals(0,holder.getInt("count"));
        assertFalse(AuxiliaryBlockEntityMigration.migrate(chunk,snapshot).changed());
        goblet.getCompound("FluidHolder").putString("Fluid","minecraft:water");goblet.getCompound("FluidHolder").putInt("Count",1);
        assertFalse(AuxiliaryBlockEntityMigration.migrate(CityPreservationTest.chunk(goblet,"supplementaries:goblet"),snapshot).changed());
    }
    @Test void statelessDecorationInventoryIsRecoveredOnceAsNativeBookItem() throws Exception {
        var source=TagParser.parseTag("{id:'moa_decor_bath:letreropisomojado',x:12,y:80,z:-3,Items:[{Slot:0b,id:'minecraft:written_book',Count:1b,tag:{title:'Ashley Secret',author:'lowden',pages:[],resolved:1b}}]}");
        var chunk=new CompoundTag();assertEquals(1,ObsoleteDecorEntityMigration.recover(chunk,source,id->true));
        var drop=chunk.getList("entities",10).getCompound(0);
        var stack=ItemStack.parse(RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY),drop.getCompound("Item")).orElseThrow();
        assertEquals(1,stack.getCount());assertEquals("minecraft:written_book",BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        assertEquals("Ashley Secret",drop.getCompound("Item").getCompound("components").getCompound("minecraft:written_book_content").getCompound("title").getString("raw"));
        assertEquals(-32768,drop.getShort("Age"));assertTrue(drop.hasUUID("UUID"));
        ObsoleteDecorEntityMigration.recover(chunk,source,id->true);assertEquals(1,chunk.getList("entities",10).size());
    }
    @Test void statelessCleanupRequiresRegistryProofAndRetainsModernBlockPalette() throws Exception {
        var entity=CityPreservationTest.entity("engineersdecor:tet_straight_pipe_valve");
        var block="immersive_engineer_decor_controls_tool_reforged:straight_pipe_valve";
        var chunk=CityPreservationTest.chunk(entity,block);
        var unverified=new CompatibilitySnapshot(Set.of(),Map.of(),Map.of());
        assertFalse(AuxiliaryBlockEntityMigration.migrate(chunk,unverified).changed());
        var verified=new CompatibilitySnapshot(Set.of(),Map.of(),Map.of(),Set.of(),Map.of(),Map.of(),Set.of(block));
        assertTrue(AuxiliaryBlockEntityMigration.migrate(chunk,verified).changed());
        assertTrue(chunk.getList("block_entities",10).isEmpty());
        assertEquals(block,chunk.getList("sections",10).getCompound(0).getCompound("block_states").getList("palette",10).getCompound(0).getString("Name"));
        assertFalse(AuxiliaryBlockEntityMigration.migrate(chunk,verified).changed());
    }
    @Test void unavailableDecorationContentsFailBeforePublishingAnyDrops() throws Exception {
        var source=TagParser.parseTag("{id:'moa_decor_bath:letreropisomojado',Items:[{Slot:0b,id:'minecraft:diamond',Count:3b},{Slot:1b,id:'unknown:precious',Count:1b}]}");
        var chunk=new CompoundTag();assertThrows(IllegalArgumentException.class,()->ObsoleteDecorEntityMigration.recover(chunk,source,id->id.equals("minecraft:diamond")));
        assertTrue(chunk.getList("entities",10).isEmpty());
    }
    @Test void failedStaticRecoveryAbortsBeforeChangingTheSourceChunk() throws Exception {
        var entity=TagParser.parseTag("{id:'moa_decor_bath:letreropisomojado',x:0,y:0,z:0,Items:[{Slot:0b,id:'unknown:valuable',Count:1b}]}");
        String target="moa_bath:wet_floor_sign";var chunk=CityPreservationTest.chunk(entity,target);var before=chunk.copy();
        var stats=new com.ashley.blockmigrator.migration.MigrationStatistics();
        var set=com.ashley.blockmigrator.migration.compile.CompiledMigrationSet.empty(stats);
        var snapshot=new CompatibilitySnapshot(Set.of(),Map.of(),Map.of(),Set.of(),Map.of(),Map.of(),Set.of(target));
        var result=ChunkMigration.migrateChunk("minecraft:overworld",0,0,chunk,set,stats,new com.ashley.blockmigrator.migration.EncounterReporter(0),null,false,snapshot);
        assertTrue(result.aborted());assertEquals(before,chunk);
        assertThrows(com.ashley.blockmigrator.migration.MigrationLoadException.class,()->
                com.ashley.blockmigrator.migration.MigrationLoadException.requireComplete(result,"minecraft:overworld",0,0));
    }
}
