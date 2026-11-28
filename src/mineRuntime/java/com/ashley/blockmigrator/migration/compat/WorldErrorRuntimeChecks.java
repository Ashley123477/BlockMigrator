package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.MigrationManager;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("blockmigrator")
@PrefixGameTestTemplate(false)
@net.neoforged.fml.common.EventBusSubscriber(modid="blockmigrator",bus=net.neoforged.fml.common.EventBusSubscriber.Bus.MOD)
public final class WorldErrorRuntimeChecks {
    @net.neoforged.bus.api.SubscribeEvent
    public static void recipePack(net.neoforged.neoforge.event.AddPackFindersEvent event) {
        event.addPackFinders(ResourceLocation.parse("blockmigrator:recipe_repairs"),net.minecraft.server.packs.PackType.SERVER_DATA,
                net.minecraft.network.chat.Component.literal("Recipe repair validation"),net.minecraft.server.packs.repository.PackSource.BUILT_IN,true,
                net.minecraft.server.packs.repository.Pack.Position.TOP);
    }
    private static CompoundTag chunk(CompoundTag entity,String block) {
        var chunk=new CompoundTag();var entities=new ListTag();entities.add(entity);chunk.put("block_entities",entities);
        var section=new CompoundTag();section.putByte("Y",(byte)(entity.getInt("y")>>4));
        var states=new CompoundTag();var palette=new ListTag();var state=new CompoundTag();state.putString("Name",block);palette.add(state);
        states.put("palette",palette);section.put("block_states",states);var sections=new ListTag();sections.add(section);chunk.put("sections",sections);return chunk;
    }
    private static CompoundTag convert(GameTestHelper h,CompoundTag chunk) {
        var set=MigrationManager.INSTANCE.current();h.assertTrue(set!=null,"Migration set absent");
        var result=AuxiliaryBlockEntityMigration.migrate(chunk,set.compatibility(),set);
        h.assertTrue(result.warnings().isEmpty(),result.warnings().toString());
        var items=ApprovedItemMigration.migrateChunk(chunk);h.assertTrue(items.warnings().isEmpty(),items.warnings().toString());
        EmptyItemStackMigration.migrate(chunk.getList("block_entities",10));return chunk;
    }
    private static CompoundTag nativeRoundTrip(GameTestHelper h,CompoundTag data,String block) {
        var state=BuiltInRegistries.BLOCK.get(ResourceLocation.parse(block)).defaultBlockState();
        var pos=new BlockPos(data.getInt("x"),data.getInt("y"),data.getInt("z"));
        var live=BlockEntity.loadStatic(pos,state,data,h.getLevel().registryAccess());h.assertTrue(live!=null,"Native entity did not load");
        var saved=live.saveWithFullMetadata(h.getLevel().registryAccess());
        var again=BlockEntity.loadStatic(pos,state,saved,h.getLevel().registryAccess());h.assertTrue(again!=null,"Native reload failed");
        h.assertTrue(saved.equals(again.saveWithFullMetadata(h.getLevel().registryAccess())),"Native save/reload changed data");return saved;
    }
    @GameTest(template="test_empty",timeoutTicks=100)
    public static void bankMoneyItemsAndOwnerSurviveNativeSaveReload(GameTestHelper h)throws Exception {
        var old=TagParser.parseTag("{id:'calemieconomy:bank',x:0,y:64,z:0,Currency:{Amount:123456789012L},Security:{OwnerName:'Calemi'},Items:[{Slot:0b,id:'calemieconomy:coin_gold',Count:19b},{Slot:1b,id:'calemieconomy:wallet',Count:1b,tag:{Currency:{Amount:777L}}}]}");
        var data=convert(h,chunk(old,"ceconomy:bank")).getList("block_entities",10).getCompound(0);
        var saved=nativeRoundTrip(h,data,"ceconomy:bank");
        h.assertTrue(saved.getLong("Currency")==123456789012L,"Bank balance changed");
        h.assertTrue(saved.getCompound("Security").getUUID("OwnerID").equals(UUID.fromString("bd05f849-400d-4227-b298-35d059b24dfa")),"Owner lost");
        var stock=saved.getCompound("Inventory").getList("Items",10);h.assertTrue(stock.size()==2,"Bank lost stock");
        for(Tag raw:stock) {
            var item=(CompoundTag)raw;
            if(item.getInt("Slot")==0)h.assertTrue(item.getString("id").equals("ceconomy:wallet")&&item.getCompound("components").getLong("ceconomy:wallet_currency")==777L,"Wallet slot or money changed");
            else h.assertTrue(item.getInt("Slot")==1&&item.getString("id").equals("ceconomy:gold_coin")&&item.getInt("count")==19,"Coin slot or stock changed");
        }
        var previousVersion=saved.copy();
        for(Tag raw:previousVersion.getCompound("Inventory").getList("Items",10)){
            var item=(CompoundTag)raw;item.putByte("Slot",(byte)(1-item.getInt("Slot")));
        }
        h.assertTrue(EconomyInfrastructureMigration.repairReversedBankSlots(previousVersion),"Earlier inverse bank layout not repaired");
        h.assertTrue(saved.equals(nativeRoundTrip(h,previousVersion,"ceconomy:bank")),"Earlier bank repair changed money or inventory");
        h.succeed();
    }
    @GameTest(template="test_empty",timeoutTicks=100)
    public static void emptyGobletDecodesWithInstalledMoonlight(GameTestHelper h)throws Exception {
        var old=TagParser.parseTag("{id:'supplementaries:goblet',x:0,y:64,z:0,FluidHolder:{Fluid:'minecraft:empty',Count:0,CachedColor:0}}");
        var data=convert(h,chunk(old,"supplementaries:goblet")).getList("block_entities",10).getCompound(0);
        var saved=nativeRoundTrip(h,data,"supplementaries:goblet");
        h.assertTrue(saved.getCompound("fluid").getString("id").equals("moonlight:empty"),"Empty goblet did not retain native fluid identity: "+saved);h.succeed();
    }
    @GameTest(template="test_empty",timeoutTicks=100)
    public static void recoveredBookUsesVanillaEntityPersistenceAndUnlimitedLifetime(GameTestHelper h)throws Exception {
        var source=TagParser.parseTag("{id:'moa_decor_bath:letreropisomojado',x:0,y:64,z:0,Items:[{Slot:0b,id:'minecraft:written_book',Count:1b,tag:{title:'Ashley Secret',author:'lowden',pages:[],resolved:1b}}]}");
        var data=chunk(source,"moa_bath:wet_floor_sign");
        // The actual mod's block name is obtained through the accepted source rule below.
        var rule=MigrationManager.INSTANCE.current().match("moa_decor_bath:letreropisomojado",com.ashley.blockmigrator.migration.state.BlockStateTag.ofId("moa_decor_bath:letreropisomojado"));
        h.assertTrue(rule!=null,"Wet-floor-sign rule absent");data=chunk(source,rule.targetId());convert(h,data);
        h.assertTrue(data.getList("block_entities",10).isEmpty(),"Obsolete decoration entity retained");
        var drop=data.getList("entities",10).getCompound(0);
        var loaded=EntityType.loadEntityRecursive(drop,h.getLevel(),entity->entity);
        h.assertTrue(loaded instanceof ItemEntity,"Recovery did not decode as vanilla item entity");var item=(ItemEntity)loaded;
        for(int i=0;i<10;i++)item.tick();
        var saved=new CompoundTag();h.assertTrue(item.save(saved),"Item did not save");
        h.assertTrue(saved.getShort("Age")==-32768,"Recovered item has finite lifetime");
        var again=(ItemEntity)EntityType.loadEntityRecursive(saved,h.getLevel(),entity->entity);
        h.assertTrue(again!=null&&again.getItem().getCount()==1,"Recovered book lost on native reload");h.succeed();
    }
    @GameTest(template="test_empty",timeoutTicks=100)
    public static void metalCraftingResultIsRecoveredBeforeNativeSlotClearing(GameTestHelper h)throws Exception {
        var source=TagParser.parseTag("{id:'engineersdecor:tet_metal_crafting_table',x:0,y:64,z:0,Items:[{Slot:10b,id:'thermal:silver_dust',Count:1b},{Slot:2b,id:'minecraft:iron_ingot',Count:3b}]}");
        var block="immersive_engineer_decor_controls_tool_reforged:metal_crafting_table";
        var data=convert(h,chunk(source,block));var saved=nativeRoundTrip(h,data.getList("block_entities",10).getCompound(0),block);
        h.assertTrue(saved.getList("Items",10).size()==1,"Crafting input lost");h.assertTrue(saved.getList("Items",10).getCompound(0).getInt("count")==3,"Crafting input count changed");
        var drop=data.getList("entities",10).getCompound(0);h.assertTrue(drop.getCompound("Item").getString("id").equals("immersiveengineering:dust_silver"),"Silver dust not recovered");
        h.assertTrue(EntityType.loadEntityRecursive(drop,h.getLevel(),entity->entity) instanceof ItemEntity,"Silver recovery not native");h.succeed();
    }
    @GameTest(template="test_empty",timeoutTicks=100)
    public static void permanentRecipeRepairsLoadWithCreate610(GameTestHelper h) {
        var manager=h.getLevel().getRecipeManager();
        for(String id:new String[]{"createdeco:placard","neoncraft:c_orange_crafting","createcafe:mixing/blood_tea_mixing","createcafe:mixing/syrups/vanilla_syrup_mixing2","createcafe:mixing/syrups/mint_syrup_mixing"})
            h.assertTrue(manager.byKey(ResourceLocation.parse(id)).isPresent(),"Repaired recipe did not load: "+id);
        for(String id:new String[]{"nfm:beige_modern_sofa","createcafe:compat/mana_infusion/mana_berries","createcafe:compat/altar/blood_orange","createcafe:compat/altar/blood_orange2"})
            h.assertTrue(manager.byKey(ResourceLocation.parse(id)).isEmpty(),"Unavailable optional recipe should be skipped: "+id);
        h.succeed();
    }
    @GameTest(template="test_empty",timeoutTicks=300)
    public static void actualSourceDecorationAndSignContentsDecodeWithoutLoss(GameTestHelper h)throws Exception {
        var dir=java.nio.file.Path.of("..","reports","world-error-payloads");
        int locations=0,recovered=0;var set=MigrationManager.INSTANCE.current();
        try(var files=java.nio.file.Files.newDirectoryStream(dir,"source-chunk-*.nbt")) {
            for(var file:files) {
                CompoundTag sourceChunk;
                try(var in=new java.io.DataInputStream(java.nio.file.Files.newInputStream(file))){sourceChunk=NbtIo.read(in);}
                for(Tag raw:sourceChunk.getList("block_entities",10)) {
                    var old=(CompoundTag)raw;String id=old.getString("id");
                    if (!(id.startsWith("moa_decor_bath:")||id.startsWith("engineersdecor:")||SupplementariesSignMigration.isLegacyId(id)))continue;
                    if(old.getList("Items",10).isEmpty())continue;
                    var before=FramedBlocksMigration.blockStateAt(sourceChunk,old);h.assertTrue(before!=null,"Source block state absent");
                    var rule=set.match(before.id(),before);
                    String target=SupplementariesSignMigration.isLegacyId(id)?SupplementariesSignMigration.migrate(before).id():rule==null?before.id():rule.targetId();
                    var converted=convert(h,chunk(old.copy(),target));locations++;
                    int expected=0;
                    for(Tag entry:old.getList("Items",10)) {
                        var item=(CompoundTag)entry;
                        if(!ApprovedItemMigration.removed(item.getString("id"))&&!EmptyItemStackMigration.empty(item))expected+=item.getInt("Count");
                    }
                    int actual=0;
                    for(Tag entry:converted.getList("entities",10)) {
                        var drop=(CompoundTag)entry;var entity=EntityType.loadEntityRecursive(drop,h.getLevel(),value->value);
                        h.assertTrue(entity instanceof ItemEntity,"Actual source contents did not decode: "+id);actual+=((ItemEntity)entity).getItem().getCount();recovered++;
                    }
                    h.assertTrue(actual==expected,"Actual source inventory lost stock at "+old.getInt("x")+","+old.getInt("y")+","+old.getInt("z")+": "+actual+"/"+expected);
                    if(!converted.getList("block_entities",10).isEmpty())nativeRoundTrip(h,converted.getList("block_entities",10).getCompound(0),target);
                }
            }
        }
        h.assertTrue(locations==45,"Incomplete source fixture coverage: "+locations);
        java.nio.file.Files.writeString(dir.resolve("native-recovery-validation.txt"),"Validated 45 source locations; "+recovered+" native recovered stacks. Six approved NeonCraft component removals.\n");h.succeed();
    }
}
