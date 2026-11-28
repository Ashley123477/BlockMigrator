package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.TestSupport;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ApprovedItemMigrationTest {
    @Test void approvedMaterialPrioritiesAndNutButterPreserveQuantityAndSlot() {
        var aliases=java.util.Map.of("thermal:raw_nickel","immersiveengineering:raw_nickel",
                "thermal:raw_tin","mekanism:raw_tin","thermal:nickel_ingot","moremekanismprocessing:nickel_ingot",
                "thermal:silver_ingot","moremekanismprocessing:silver_ingot","thermal:apatite","moremekanismprocessing:gem_apatite",
                "thermal:peanut_butter","delightful:nut_butter_bottle");
        for(var entry:aliases.entrySet()) {
            var root=CityPreservationTest.entity("minecraft:chest");var items=new ListTag();items.add(CityPreservationTest.item(entry.getKey(),7,2));root.put("Items",items);
            var result=ApprovedItemMigration.migrate(root,id->true,id->true);assertEquals(1,result.renamed());
            var actual=root.getList("Items",10).getCompound(0);assertEquals(entry.getValue(),actual.getString("id"));assertEquals(7,actual.getInt("count"));assertEquals(2,actual.getInt("Slot"));
        }
    }
    @Test void approvedThermalSatchelAndRichSlagAreRemovedWithoutOtherStockChanges() {
        var root=CityPreservationTest.entity("minecraft:chest");var items=new ListTag();
        for(String id:java.util.List.of("thermal:satchel","thermal:rich_slag","minecraft:diamond")) {
            var item=new CompoundTag();item.putString("id",id);item.putByte("Count",(byte)3);items.add(item);
        }
        root.put("Items",items);var result=ApprovedItemMigration.migrate(root,id->true,id->true);
        assertEquals(2,result.removed());assertEquals(1,root.getList("Items",10).size());assertEquals("minecraft:diamond",root.getList("Items",10).getCompound(0).getString("id"));
    }
    @Test void thermalNiterAndSulfurUseNativeResourcesWithoutLosingStock() {
        var root=CityPreservationTest.entity("minecraft:chest");var stock=new ListTag();
        String[] names={"niter","niter_dust","sulfur","sulfur_dust"};
        String[] targets={"crimeadditions:niter","crimeadditions:niter_dust","crimeadditions:sulfur","mekanism:dust_sulfur"};
        for(int i=0;i<names.length;i++) {
            var item=CityPreservationTest.item("thermal:"+names[i],16+i,7+i);
            var data=new CompoundTag();data.putString("migration_marker","original-"+i);
            var tag=new CompoundTag();tag.put("custom_data",data);item.put("tag",tag);stock.add(item);
        }
        root.put("Items",stock);var missing=root.copy();
        assertFalse(ApprovedItemMigration.migrate(missing,id->false,id->true).changed());assertEquals(root,missing);
        assertEquals(4,migrate(root).renamed());
        for(int i=0;i<names.length;i++) {
            var item=root.getList("Items",10).getCompound(i);
            assertEquals(targets[i],item.getString("id"));assertEquals(16+i,item.getInt("count"));assertEquals(7+i,item.getInt("Slot"));
            assertTrue(item.getCompound("components").getCompound("minecraft:custom_data").toString().contains("original-"+i));
        }
        var once=root.copy();assertFalse(migrate(root).changed());assertEquals(once,root);
    }
    @Test void oilSandsPreserveCountsSlotsTradeKeysAndAwaitRegisteredTargets() throws Exception {
        var root=CityPreservationTest.entity("ceconomy:trading_post");
        root.putString("FileKey","oil_sand_trade");
        var stock=new ListTag();
        stock.add(CityPreservationTest.item("thermal:oil_sand",37,4));
        stock.add(CityPreservationTest.item("thermal:oil_red_sand",19,8));
        root.put("Items",stock);
        var missing=root.copy();
        assertFalse(ApprovedItemMigration.migrate(missing,id->false,id->true).changed());
        assertEquals(root,missing);
        assertEquals(2,migrate(root).renamed());
        var items=root.getList("Items",10);
        assertEquals("crimeadditions:oil_sand",items.getCompound(0).getString("id"));
        assertEquals("crimeadditions:oil_red_sand",items.getCompound(1).getString("id"));
        assertEquals(37,items.getCompound(0).getInt("count"));
        assertEquals(19,items.getCompound(1).getInt("count"));
        assertEquals(4,items.getCompound(0).getInt("Slot"));
        assertEquals(8,items.getCompound(1).getInt("Slot"));
        assertEquals("oil_sand_trade",root.getString("FileKey"));
        assertFalse(migrate(root).changed());
        try(var input=getClass().getResourceAsStream("/migrations/thermal_oil_sands_to_crimeadditions.json")) {
            var pack=com.ashley.blockmigrator.migration.pack.MigrationPackSchema.parse("oil",new String(input.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));
            assertFalse(pack.isError());
            assertEquals(java.util.List.of("crimeadditions"),pack.pack().pack().requiredMods());
            assertEquals(2,pack.pack().pack().rules().size());
            assertEquals("crimeadditions:oil_sand",pack.pack().pack().rules().get(0).to());
            assertEquals("crimeadditions:oil_red_sand",pack.pack().pack().rules().get(1).to());
        }
    }
    @BeforeAll static void setup(){TestSupport.ensureBootstrapped();}
    private static ApprovedItemMigration.Outcome migrate(CompoundTag root){return ApprovedItemMigration.migrate(root,id->true,id->true);}
    @Test void standaloneEconomyMigrationPreservesLinkOwnershipAndFractionalPrice() {
        var post=CityPreservationTest.entity("calemieconomy:trading_post");
        var owner=java.util.UUID.randomUUID();var security=new CompoundTag();
        security.putUUID("OwnerID",owner);security.putString("OwnerName","ShopOwner");post.put("Security",security);
        post.putString("FileKey","buy_gold_coin");post.putBoolean("IsDynamic",true);
        post.putDouble("CurrentPrice",123.75);post.putLong("StartingPrice",120);
        post.putDouble("PriceVaryRate",0.5);post.putDouble("PriceStableRate",0.25);
        post.putInt("PriceRecoveryTicks",400);post.put("StackForSale",CityPreservationTest.item("calemieconomy:coin_gold",1,0));
        var items=new ListTag();items.add(CityPreservationTest.item("calemieconomy:coin_gold",19,6));post.put("Items",items);
        TradingPostMigration.convert(post);migrate(post);
        assertEquals("ceconomy:trading_post",post.getString("id"));assertEquals("buy_gold_coin",post.getString("FileKey"));
        assertEquals(owner,post.getUUID("OwnerID"));assertEquals("ShopOwner",post.getString("OwnerName"));
        assertEquals(123.75,post.getDouble("CurrentPrice"));assertTrue(post.getBoolean("IsDynamic"));
        assertEquals(0.5,post.getDouble("PriceVaryRate"));assertEquals(0.25,post.getDouble("PriceStableRate"));assertEquals(400,post.getInt("PriceRecoveryTicks"));
        assertEquals("ceconomy:gold_coin",post.getCompound("TradeStack").getString("id"));
        var stock=post.getCompound("Inventory").getList("Items",10).getCompound(0);
        assertEquals("ceconomy:gold_coin",stock.getString("id"));assertEquals(19,stock.getInt("count"));assertEquals(6,stock.getInt("Slot"));
    }
    @Test void spreadsheetKeySurvivesNativeTradeNbtRoundTrip() {
        var legacy=CityPreservationTest.entity("calemieconomy:trading_post");legacy.putString("FileKey","buy_tomato_seeds");legacy.put("StackForSale",CityPreservationTest.item("thermal:tomato_seeds",1,0));
        TradingPostMigration.convert(legacy);migrate(legacy);String key=TradingPostFileKey.read(legacy);
        var saved=new CompoundTag();saved.putString("id","ceconomy:trading_post");TradingPostFileKey.write(saved,key);
        assertEquals("buy_tomato_seeds",saved.getString("FileKey"));assertEquals("farmersdelight:tomato_seeds",legacy.getCompound("TradeStack").getString("id"));
        var empty=new CompoundTag();TradingPostFileKey.write(empty,TradingPostFileKey.read(new CompoundTag()));assertFalse(empty.contains("FileKey"));
    }
    @Test void tradingPostsRetireOldGunsTinkerMaterialsAndCarsWhileProtectingOtherStock() {
        for(String owner:new String[]{"calemieconomy:trading_post","ceconomy:trading_post"}) {
            var post=CityPreservationTest.entity(owner);var inventory=new ListTag();
            for(String id:new String[]{"cgm:bullet","tconstruct:seared_brick","ashleyscrimeadditions:prison_keycard","sophisticatedbackpacks:gold_backpack","car:key"})inventory.add(CityPreservationTest.item(id,19,6));
            inventory.add(CityPreservationTest.item("dustrial_decor:cardboard",2,12));post.put("Items",inventory);post.put("StackForSale",CityPreservationTest.item("cgm:shotgun",1,0));
            post.putString("FileKey","test_sheet_row");
            var outcome=migrate(post);assertEquals(5,outcome.removed());assertEquals(2,post.getList("Items",10).size());
            assertTrue(post.getCompound("StackForSale").isEmpty());assertEquals(19,post.getList("Items",10).getCompound(0).getByte("Count"));assertEquals("test_sheet_row",post.getString("FileKey"));
            assertEquals(0,RetiredBlockEntityMigration.removeCarItems(post,0));
            var once=post.copy();assertFalse(migrate(post).changed());assertEquals(once,post);
        }
    }
    @Test void retiredPlaneAndNeonTradeStockIsRemovedAndMappedTinkerDecorStillConverts() {
        var root=CityPreservationTest.entity("ceconomy:trading_post");root.putString("FileKey","old_shop");var items=new ListTag();
        items.add(CityPreservationTest.item("simpleplanes:plane",4,1));items.add(CityPreservationTest.item("neoncraft2:neon_tube",8,2));
        items.add(CityPreservationTest.item("tconstruct:clear_item_frame",16,3));root.put("Items",items);
        var out=migrate(root);assertEquals(2,out.removed());assertEquals(1,out.renamed());
        assertEquals(1,root.getList("Items",10).size());assertEquals("quark:glass_item_frame",root.getList("Items",10).getCompound(0).getString("id"));
        assertEquals(16,root.getList("Items",10).getCompound(0).getInt("count"));assertEquals("old_shop",root.getString("FileKey"));
    }
    @Test void thermalSeedSuccessorsArePlantableEquivalentsAndMissingCropsAreRemovedFromTrades() {
        var post=CityPreservationTest.entity("ceconomy:trading_post");post.putString("FileKey","seed_shop");var items=new ListTag();
        String[] old={"coffee","eggplant","flax","hops","onion","rice","strawberry","tomato","corn"};
        String[] targets={"createcafe:coffee_seeds","culturaldelights:eggplant_seeds","supplementaries:flax_seeds","alcocraftplus:hop_seeds","farmersdelight:onion","farmersdelight:rice","neapolitan:strawberry_pips","farmersdelight:tomato_seeds","culturaldelights:corn_kernels"};
        for(int i=0;i<old.length;i++)items.add(CityPreservationTest.item("thermal:"+old[i]+"_seeds",16,i));
        items.add(CityPreservationTest.item("thermal:amaranth_seeds",16,9));post.put("Items",items);
        var out=migrate(post);assertEquals(9,out.renamed());assertEquals(1,out.removed());assertEquals("seed_shop",post.getString("FileKey"));
        for(int i=0;i<targets.length;i++){var item=post.getList("Items",10).getCompound(i);assertEquals(targets[i],item.getString("id"));assertEquals(16,item.getInt("count"));assertEquals(i,item.getInt("Slot"));}
        var once=post.copy();assertFalse(migrate(post).changed());assertEquals(once,post);
    }
    @Test void newApprovedEquipmentAndBackpackRemovalsKeepBackpackUpgradesAndUnapprovedResources() {
        var root=new CompoundTag();var list=new ListTag();
        for(String id:new String[]{"ashleyscrimeadditions:prison_boots","ashleyscrimeadditions:green_keycard","tconstruct:plate_helmet","tconstruct:manyullyn_ingot","bettershears3:diamond_shears","sophisticatedbackpacks:netherite_backpack"})list.add(CityPreservationTest.item(id,1,3));
        list.add(CityPreservationTest.item("ashleyscrimeadditions:crushed_psilocybin_piece",4,8));list.add(CityPreservationTest.item("sophisticatedbackpacks:stack_upgrade_tier_1",1,9));root.put("Items",list);
        assertEquals(6,migrate(root).removed());assertEquals(2,root.getList("Items",10).size());
    }
    @Test void thermalProduceSurvivesBothTradingPostsAndOrdinaryInventories() {
        String[] old={"corn","eggplant","onion","rice","tomato","coffee","flax","hops","strawberry","tea"};
        String[] target={"culturaldelights:corn_cob","culturaldelights:eggplant","farmersdelight:onion","farmersdelight:rice","farmersdelight:tomato","createcafe:coffee_fruit","supplementaries:flax","alcocraftplus:hop","neapolitan:strawberries","delightful:green_tea_leaf"};
        for(String owner:new String[]{"calemieconomy:trading_post","ceconomy:trading_post","minecraft:chest"}) {
            var root=CityPreservationTest.entity(owner);root.putString("FileKey","produce_shop");var list=new ListTag();
            for(int i=0;i<old.length;i++)list.add(CityPreservationTest.item("thermal:"+old[i],17,i));root.put("Items",list);
            var outcome=migrate(root);assertEquals(10,outcome.renamed());assertEquals(0,outcome.removed());
            assertEquals("produce_shop",root.getString("FileKey"));
            for(int i=0;i<old.length;i++){var item=root.getList("Items",10).getCompound(i);assertEquals(target[i],item.getString("id"));assertEquals(17,item.getInt("count"));assertEquals(i,item.getInt("Slot"));}
            var once=root.copy();assertFalse(migrate(root).changed());assertEquals(once,root);
        }
    }
    @Test void approvedRetirementsKeepOtherItemsAndEquipmentPositions() {
        var root=new CompoundTag();var list=new ListTag();
        for(String id:new String[]{"cgm:bullet","additionalguns:ace_of_spades","tconstruct:pickaxe","tconstruct:hammer_head_cast",
                "thermal:bell_pepper_seeds","thermal:frost_melon_seeds","buddycards:card","neoncraft2:letter_a","ae2things:disk_drive_64k",
                "ae2:item_storage_cell_64k","tconstruct:smeltery_controller","thermal:device_water_gen"})list.add(CityPreservationTest.item(id,12,3));
        list.add(CityPreservationTest.item("minecraft:diamond",7,21));root.put("Items",list);
        assertEquals(12,migrate(root).removed());assertEquals(1,root.getList("Items",10).size());assertEquals(21,root.getList("Items",10).getCompound(0).getInt("Slot"));
        assertFalse(ApprovedItemMigration.removed("thermal:corn_block"));assertFalse(ApprovedItemMigration.removed("tconstruct:clear_item_frame"));
        assertFalse(ApprovedItemMigration.removed("ae2:spatial_storage_cell_128"));assertFalse(ApprovedItemMigration.removed("ae2:cell_component_64k"));
        var once=root.copy();assertFalse(migrate(root).changed());assertEquals(once,root);
    }
    @Test void individualCoinsAndExistingFurnitureAndDrinkSuccessorsKeepCountsAndSlots() {
        var root=new CompoundTag();var list=new ListTag();
        String[] old={"calemieconomy:coin_copper","calemieconomy:coin_netherite","calemieconomy:raritanium","cfm:trampoline","alcocraft:spruce_mug_kvass","chipped:blackstone_48"};
        String[] modern={"ceconomy:copper_coin","ceconomy:netherite_coin","ceconomy:raritanium","cfm:blue_trampoline","alcocraftplus:kvass","chipped:stacked_blackstone_bricks"};
        for(int i=0;i<old.length;i++)list.add(CityPreservationTest.item(old[i],37,i+10));root.put("Items",list);
        assertEquals(old.length,migrate(root).renamed());var out=root.getList("Items",10);
        for(int i=0;i<old.length;i++){assertEquals(modern[i],out.getCompound(i).getString("id"));assertEquals(37,out.getCompound(i).getInt("count"));assertEquals(i+10,out.getCompound(i).getInt("Slot"));}
        var once=root.copy();assertFalse(migrate(root).changed());assertEquals(once,root);
        var unavailable=new CompoundTag();unavailable.put("Item",CityPreservationTest.item("cfm:trampoline",3,7));var before=unavailable.copy();
        assertFalse(ApprovedItemMigration.migrate(unavailable,id->false,id->true).changed());assertEquals(before,unavailable);
    }
    @Test void copycatMaterialAndEmbeddedControllerAreConvertedWithoutChangingOtherStates() {
        var root=CityPreservationTest.entity("create:copycat");var material=new CompoundTag();material.putString("Name","chipped:blackstone_48");root.put("Material",material);
        root.put("Item",CityPreservationTest.item("chipped:blackstone_48",1,0));root.putString("extra","preserved");
        assertEquals(2,migrate(root).renamed());assertEquals("chipped:stacked_blackstone_bricks",root.getCompound("Material").getString("Name"));assertEquals("preserved",root.getString("extra"));
        var item=CityPreservationTest.item("immersiveengineering:wooden_crate",1,6);var data=new CompoundTag();var state=new CompoundTag();state.putString("Name","tconstruct:smeltery_controller");data.put("blockState",state);item.put("tag",data);
        var wrapper=new CompoundTag();wrapper.put("Item",item);assertEquals(1,migrate(wrapper).removed());assertEquals("minecraft:air",wrapper.getCompound("Item").getCompound("tag").getCompound("blockState").getString("Name"));
        var untouched=CityPreservationTest.entity("other:entity");untouched.put("Material",material);var before=untouched.copy();assertFalse(migrate(untouched).changed());assertEquals(before,untouched);
    }
    @Test void walletBalanceCountNameAndSlotSurviveAndSecondPassDoesNothing() {
        var wallet=CityPreservationTest.item("calemieconomy:wallet",1,12);var tag=new CompoundTag();var currency=new CompoundTag();currency.putLong("Amount",9_876_543_210L);tag.put("Currency",currency);
        var display=new CompoundTag();display.putString("Name","{\"text\":\"Savings\"}");tag.put("display",display);wallet.put("tag",tag);
        var root=new CompoundTag();root.put("Item",wallet);var outcome=migrate(root);assertEquals(1,outcome.renamed());assertTrue(outcome.warnings().isEmpty());
        var modern=root.getCompound("Item");assertEquals("ceconomy:wallet",modern.getString("id"));assertEquals(1,modern.getInt("count"));assertEquals(12,modern.getInt("Slot"));
        assertEquals(9_876_543_210L,modern.getCompound("components").getLong("ceconomy:wallet_currency"));assertTrue(modern.getCompound("components").getString("minecraft:custom_name").contains("Savings"));
        var saved=root.copy();assertFalse(migrate(root).changed());assertEquals(saved,root);
    }
    @Test void nestedDonorContainersConvertAllToysAndKeepAmounts() {
        var root=new CompoundTag();var nested=new CompoundTag();var items=new ListTag();
        String[] old={"dragondelender","wither","warden"},targets={"p_ender_dragon","p_wither","p_warden"};
        for(int i=0;i<3;i++)items.add(CityPreservationTest.item("moa_decor_toys:"+old[i],13,i+5));nested.put("Items",items);root.put("BlockEntityTag",nested);
        assertEquals(3,migrate(root).renamed());var modern=root.getCompound("BlockEntityTag").getList("Items",10);
        for(int i=0;i<3;i++){assertEquals("moa_toys:"+targets[i],modern.getCompound(i).getString("id"));assertEquals(13,modern.getCompound(i).getInt("count"));assertEquals(i+5,modern.getCompound(i).getInt("Slot"));}
    }
    @Test void removalsKeepOtherSlotsAndNpcEntities() {
        var npc=CityPreservationTest.entity("flashnpcs:npc");var inventory=new ListTag();
        for(String id:new String[]{"tconstruct:plate_cast","waterframes:frame","flashnpcs:npc_editor"})inventory.add(CityPreservationTest.item(id,12,3));
        var diamond=CityPreservationTest.item("minecraft:diamond",8,19);inventory.add(diamond);npc.put("Inventory",inventory);
        npc.put("HeldItem",CityPreservationTest.item("flashnpcs:npc_editor",1,0));
        assertEquals(4,migrate(npc).removed());assertEquals("flashnpcs:npc",npc.getString("id"));assertEquals(1,npc.getList("Inventory",10).size());assertEquals(diamond,npc.getList("Inventory",10).getCompound(0));assertTrue(npc.getCompound("HeldItem").isEmpty());
    }
    @Test void modernContainerEntriesAreRemovedButEquipmentIndicesAreNotShifted() {
        var root=new CompoundTag();var container=new ListTag();var entry=new CompoundTag();entry.putInt("slot",4);var removed=CityPreservationTest.item("waterframes:frame",1,4);entry.put("item",removed);container.add(entry);root.put("minecraft:container",container);
        var hands=new ListTag();hands.add(removed);var diamond=CityPreservationTest.item("minecraft:diamond",1,0);hands.add(diamond);root.put("HandItems",hands);
        assertEquals(2,migrate(root).removed());assertTrue(root.getList("minecraft:container",10).isEmpty());assertEquals(2,root.getList("HandItems",10).size());assertTrue(root.getList("HandItems",10).getCompound(0).isEmpty());assertEquals(diamond,root.getList("HandItems",10).getCompound(1));
    }
    @Test void blankNamedFilterPortsAndConfiguredOrUnavailableItemsRemainIntact() {
        var filter=CityPreservationTest.item("itemfilters:tag",1,36);var tag=new CompoundTag();var display=new CompoundTag();display.putString("Name","{\"text\":\"All coloured chat\"}");tag.put("display",display);filter.put("tag",tag);
        var root=new CompoundTag();root.put("Item",filter);assertEquals(1,migrate(root).renamed());assertEquals("ftbfiltersystem:smart_filter",root.getCompound("Item").getString("id"));assertTrue(root.getCompound("Item").getCompound("components").getString("minecraft:custom_name").contains("All coloured chat"));
        tag.putString("Value","forge:ores");filter.put("tag",tag);root.put("Item",filter);var before=root.copy();var configured=migrate(root);assertFalse(configured.changed());assertFalse(configured.warnings().isEmpty());assertEquals(before,root);
        root.put("Item",CityPreservationTest.item("calemieconomy:wallet",1,0));before=root.copy();assertFalse(ApprovedItemMigration.migrate(root,id->false,id->false).changed());assertEquals(before,root);
    }
    @Test void alreadyDataFixedWalletReadsCustomDataAndRequiresCurrencyComponent() {
        var wallet=new CompoundTag();wallet.putString("id","calemieconomy:wallet");wallet.putInt("count",1);
        var components=new CompoundTag();var custom=new CompoundTag();var currency=new CompoundTag();currency.putLong("Amount",123456789L);custom.put("Currency",currency);components.put("minecraft:custom_data",custom);wallet.put("components",components);
        var root=new CompoundTag();root.put("Item",wallet);var before=root.copy();
        assertFalse(ApprovedItemMigration.migrate(root,id->true,id->false).changed());assertEquals(before,root);
        assertEquals(1,migrate(root).renamed());assertEquals(123456789L,root.getCompound("Item").getCompound("components").getLong("ceconomy:wallet_currency"));
        assertEquals(custom,root.getCompound("Item").getCompound("components").getCompound("minecraft:custom_data"));
    }
    @Test void standaloneNpcKeepsItsEntityAndSourceWhileApprovedEditorStackIsRemoved() {
        var npc=CityPreservationTest.entity("flashnpcs:npc");var items=new ListTag();items.add(CityPreservationTest.item("flashnpcs:npc_editor",1,0));npc.put("Inventory",items);
        var entities=new ListTag();entities.add(npc);var before=entities.copy();
        var result=StandaloneMigration.entities(entities,false);
        assertEquals(before,entities);assertEquals(1,result.size());assertEquals("flashnpcs:npc",result.getCompound(0).getString("id"));assertTrue(result.getCompound(0).getList("Inventory",10).isEmpty());
    }
}
