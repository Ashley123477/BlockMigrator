package com.ashley.blockmigrator.validation;

import com.ashley.blockmigrator.MigrationManager;
import com.ashley.blockmigrator.migration.compat.AuxiliaryBlockEntityMigration;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("blockmigrator")
@PrefixGameTestTemplate(false)
public final class MineRuntimeChecks {
    @GameTest(template="test_empty",timeoutTicks=100)
    public static void shellMineEveryOreSlotDecodesWithLiveTargetRegistries(GameTestHelper helper)throws Exception {check(helper,"shell");helper.succeed();}
    @GameTest(template="test_empty",timeoutTicks=100)
    public static void negativeOffsetWoodMineDecodesAndSavesCanonicalGeometry(GameTestHelper helper)throws Exception {check(helper,"negative-offset");helper.succeed();}
    private static void check(GameTestHelper helper,String name)throws Exception {
        CompoundTag original;
        try(var input=MineRuntimeChecks.class.getResourceAsStream("/mine-fixtures/"+name+"-before.snbt")) {
            original=TagParser.parseTag(new String(input.readAllBytes(),StandardCharsets.UTF_8));
        }
        var chunk=new CompoundTag();var entities=new ListTag();entities.add(original.copy());chunk.put("block_entities",entities);
        var sections=new ListTag();var section=new CompoundTag();section.putByte("Y",(byte)(original.getInt("y")>>4));var states=new CompoundTag();var palette=new ListTag();var block=new CompoundTag();
        block.putString("Name","cplots:mine_generator");palette.add(block);states.put("palette",palette);section.put("block_states",states);sections.add(section);chunk.put("sections",sections);
        var set=MigrationManager.INSTANCE.current();helper.assertTrue(set!=null,"Active migration set missing");
        var outcome=AuxiliaryBlockEntityMigration.migrate(chunk,set.compatibility(),set);
        helper.assertTrue(outcome.warnings().isEmpty(),"Conversion warnings: "+outcome.warnings());
        var converted=chunk.getList("block_entities",10).getCompound(0);helper.assertTrue(converted.getString("id").equals("cplots:mine_generator"),"Mine entity ID not converted");
        var expected=Map.of("thermal:tin_ore","mekanism:tin_ore","thermal:lead_ore","mekanism:lead_ore",
            "thermal:sulfur_ore","crimeadditions:sulfur_ore","thermal:niter_ore","crimeadditions:niter_ore","thermal:apatite_ore","crimeadditions:apatite_ore");
        for(var mapping:expected.entrySet()) {
            var rule=set.match(mapping.getKey(),com.ashley.blockmigrator.migration.state.BlockStateTag.ofId(mapping.getKey()));
            helper.assertTrue(rule!=null&&mapping.getValue().equals(rule.targetId()),"Required mapping pack inactive: "+mapping.getKey());
        }
        var before=original.getList("Items",10);var after=converted.getList("Items",10);helper.assertTrue(before.size()==after.size(),"Palette slot count changed");
        var pos=new BlockPos(original.getInt("x"),original.getInt("y"),original.getInt("z"));
        var state=BuiltInRegistries.BLOCK.get(ResourceLocation.parse("cplots:mine_generator")).defaultBlockState();
        var loaded=BlockEntity.loadStatic(pos,state,converted,helper.getLevel().registryAccess());
        helper.assertTrue(loaded instanceof Container,"CPlots mine did not decode to a container");var inventory=(Container)loaded;
        for(int index=0;index<before.size();index++) {
            var source=before.getCompound(index);var target=after.getCompound(index);String id=expected.getOrDefault(source.getString("id"),source.getString("id"));
            helper.assertTrue(target.getString("id").equals(id),"Wrong mapped ID: "+source.getString("id"));
            int slot=source.getInt("Slot"),count=source.getInt("Count");
            helper.assertTrue(target.getInt("Slot")==slot&&target.getInt("count")==count,"NBT count/slot changed");
            var stack=inventory.getItem(slot);helper.assertTrue(stack.getCount()==count&&BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(id),"Live CPlots lost mapped item/count in slot "+slot);
        }
        var saved=loaded.saveWithFullMetadata(helper.getLevel().registryAccess());helper.assertTrue(!saved.contains("RegionOffset")&&!saved.contains("RegionEdge")&&!saved.contains("HasOuterLayer"),"CPlots did not save canonical geometry");
        for(String axis:new String[]{"X","Y","Z"}) {
            helper.assertTrue(saved.getInt("RegionOffset"+axis)==original.getCompound("RegionOffset").getInt("loc"+axis),"Offset changed");
            helper.assertTrue(saved.getInt("RegionSize"+axis)==original.getCompound("RegionEdge").getInt("loc"+axis),"Size changed");
        }
        helper.assertTrue(saved.getBoolean("OuterLayer")==original.getBoolean("HasOuterLayer"),"Shell changed");
        var again=BlockEntity.loadStatic(pos,state,saved,helper.getLevel().registryAccess());
        helper.assertTrue(again instanceof Container,"Canonical reload failed");
        for(int index=0;index<after.size();index++) {
            var item=after.getCompound(index);var stack=((Container)again).getItem(item.getInt("Slot"));
            helper.assertTrue(stack.getCount()==item.getInt("count")&&BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(item.getString("id")),"Canonical reload changed inventory");
        }
        var dir=Path.of("..","reports","mine-generator-contract");Files.createDirectories(dir);
        Files.writeString(dir.resolve(name+"-runtime-after.snbt"),converted.toString());
        Files.writeString(dir.resolve(name+"-cplots-canonical.snbt"),saved.toString());
        try(var output=new java.io.DataOutputStream(Files.newOutputStream(dir.resolve(name+"-runtime-after.nbt")))) {NbtIo.write(converted,output);}
        try(var output=new java.io.DataOutputStream(Files.newOutputStream(dir.resolve(name+"-cplots-canonical.nbt")))) {NbtIo.write(saved,output);}
    }
}
