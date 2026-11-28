package com.ashley.blockmigrator.migration.compat;
import com.ashley.blockmigrator.TestSupport;
import com.ashley.blockmigrator.migration.compile.MigrationPackCompiler;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema;
import net.minecraft.nbt.*;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.*;
import java.util.*;
import java.io.StringReader;
import static org.junit.jupiter.api.Assertions.*;

class RetirementBlockerRepairTest {
    @BeforeAll static void setup(){TestSupport.ensureBootstrapped();}
    @Test void exactSourceChunkRetainsAllFivePipePayloads() throws Exception {
        try(var in=new java.io.DataInputStream(getClass().getResourceAsStream("/retirement-blockers/pipez-chunk.nbt"))) {
            var chunk=NbtIo.read(in,NbtAccounter.unlimitedHeap());int count=0;
            for(Tag raw:chunk.getList("block_entities",10)) {
                var e=(CompoundTag)raw;
                if(!e.getString("id").equals("pipez:fluid_pipe")||e.getInt("x")!=-296||e.getInt("y")!=65||e.getInt("z")<901||e.getInt("z")>905)continue;
                count++;var before=e.copy();assertEquals(Tag.TAG_LIST,e.get("ExtractingSides").getId());
                assertEquals(Tag.TAG_BYTE,e.getList("ExtractingSides",Tag.TAG_BYTE).getElementType());
                PipezMigration.convert(e,new ArrayList<>());
                assertArrayEquals(new int[]{2,0,0,0,0,0},e.getIntArray("connection"));
                assertEquals(before,e.getCompound("blockmigrator:legacy_pipez"));assertFalse(e.contains("Upgrades"));
            }
            assertEquals(5,count);
        }
    }
    @Test void fluidAndBlockEntityCountsAreNotItemStacksAndArchivesAreIdentified() {
        var fluid=new CompoundTag();fluid.putString("id","moonlight:empty");fluid.putInt("count",0);
        assertFalse(SavedPayloadClassification.isItem(fluid,"fluid"));
        var be=fluid.copy();be.putString("id","cfm:trampoline");be.putInt("Count",9);be.remove("count");
        for(String axis:List.of("x","y","z"))be.putInt(axis,1);
        assertFalse(SavedPayloadClassification.isItem(be,"nbt"));
        assertTrue(SavedPayloadClassification.archived("blockmigrator:legacy_pipez"));
    }
    static CompoundTag observedPipe() {
        var e=new CompoundTag();e.putString("id","pipez:fluid_pipe");e.putInt("x",-296);e.putInt("y",65);e.putInt("z",901);
        for(String key:List.of("ExtractingSides","DisconnectedSides")) {
            var sides=new ListTag();for(int i=0;i<6;i++)sides.add(ByteTag.valueOf((byte)(key.equals("ExtractingSides")&&i==0?1:0)));e.put(key,sides);
        }
        return e;
    }
    @Test void allFiveObservedListPipesPreserveAllSixSideFlagsAndInput() {
        for(int z=901;z<=905;z++) {
            var e=observedPipe();e.putInt("z",z);var before=e.copy();
            PipezMigration.validate(e);assertEquals(before,e);
            var warnings=new ArrayList<String>();PipezMigration.convert(e,warnings);
            assertArrayEquals(new int[]{2,0,0,0,0,0},e.getIntArray("connection"));
            assertEquals(before,e.getCompound("blockmigrator:legacy_pipez"));
        }
    }
    @Test void arraysRemainSupportedAndMalformedListsFailBeforeMutation() {
        var e=observedPipe();e.putByteArray("ExtractingSides",new byte[]{0,1,0,1,0,1});e.putIntArray("DisconnectedSides",new int[]{1,0,1,0,1,0});
        PipezMigration.convert(e,new ArrayList<>());assertArrayEquals(new int[]{3,2,3,2,3,2},e.getIntArray("connection"));
        for(int length:List.of(0,5,7)) {var bad=observedPipe();var l=new ListTag();for(int i=0;i<length;i++)l.add(ByteTag.valueOf((byte)0));bad.put("ExtractingSides",l);var before=bad.copy();assertThrows(IllegalArgumentException.class,()->PipezMigration.convert(bad,new ArrayList<>()));assertEquals(before,bad);}
        var bad=observedPipe();bad.getList("ExtractingSides",1).set(2,ByteTag.valueOf((byte)2));assertThrows(IllegalArgumentException.class,()->PipezMigration.validate(bad));
        var wrong=observedPipe();var ints=new ListTag();for(int i=0;i<6;i++)ints.add(IntTag.valueOf(0));wrong.put("ExtractingSides",ints);assertThrows(IllegalArgumentException.class,()->PipezMigration.validate(wrong));
    }
    static CompoundTag entity(String id) {
        var r=new CompoundTag();var p=new ListTag();var b=new ListTag();for(int i=0;i<3;i++){p.add(DoubleTag.valueOf(i+.5));b.add(IntTag.valueOf(i));}r.put("pos",p);r.put("blockPos",b);
        var e=new CompoundTag();e.putString("id",id);e.putInt("Value",19);e.putInt("Count",4);e.putString("CustomName","retained");r.put("nbt",e);return r;
    }
    @Test void nativeItemAndExperienceEntitiesPreservePositionsPayloadAndCargo() {
        var list=new ListTag();var item=entity("minecraft:item");var cargo=new CompoundTag();cargo.putString("id","minecraft:diamond");cargo.putInt("count",7);item.getCompound("nbt").put("Item",cargo);list.add(item);list.add(entity("minecraft:experience_orb"));var before=list.copy();
        var converted=TemplateEntityMigration.convert(list,CreateContraptionMigrationTest.rules(),id->id.startsWith("minecraft:"),id->id.equals("minecraft:diamond"));
        assertEquals(before,list);assertEquals(before,converted);
    }
    @Test void exactExperienceTemplatePreservesRecordPositionsAndOrbCount() throws Exception {
        try(var in=getClass().getResourceAsStream("/retirement-blockers/x-710y74z407.nbt")) {
            var source=NbtIo.readCompressed(in,NbtAccounter.unlimitedHeap()).getList("entities",10);var before=source.copy();
            var converted=TemplateEntityMigration.convert(source,CreateContraptionMigrationTest.rules(),id->id.startsWith("minecraft:"),id->true);
            assertEquals(before,source);assertEquals(source.size(),converted.size());
            for(int i=0;i<source.size();i++) {
                assertEquals(source.getCompound(i).get("pos"),converted.getCompound(i).get("pos"));
                assertEquals(source.getCompound(i).get("blockPos"),converted.getCompound(i).get("blockPos"));
                if(source.getCompound(i).getCompound("nbt").getString("id").equals("minecraft:experience_orb"))
                    assertEquals(source.getCompound(i),converted.getCompound(i));
            }
        }
    }
    @Test void trampolineUsesActualSharedNativeEntityTypeAndPreservesCountAndPayload() {
        var chunk=new CompoundTag();var sections=new ListTag();var section=new CompoundTag();section.putByte("Y",(byte)0);
        var states=new CompoundTag();var palette=new ListTag();var state=new CompoundTag();state.putString("Name","cfm:blue_trampoline");palette.add(state);states.put("palette",palette);section.put("block_states",states);sections.add(section);chunk.put("sections",sections);
        var be=new CompoundTag();be.putString("id","cfm:blue_trampoline");be.putInt("Count",9);be.putInt("Color",3);for(String axis:List.of("x","y","z"))be.putInt(axis,0);
        var list=new ListTag();list.add(be);chunk.put("block_entities",list);
        var snapshot=new CompatibilitySnapshot(Set.of(),Map.of(),Map.of(),Set.of("cfm:trampoline"),Map.of("cfm:blue_trampoline","cfm:trampoline"));
        AuxiliaryBlockEntityMigration.migrate(chunk,snapshot);
        var expected=be.copy();expected.putString("id","cfm:trampoline");assertEquals(expected,chunk.getList("block_entities",10).getCompound(0));
        ApprovedItemMigration.migrate(chunk,id->true,id->true);
        assertEquals(expected,chunk.getList("block_entities",10).getCompound(0),"The later item pass must not rename a trampoline entity's Count payload");
    }
    @Test void seatingEntityRenamePreservesEveryFieldAndPassenger() {
        var seat=new CompoundTag();seat.putString("id","decorative_blocks:dummy");seat.putUUID("UUID",UUID.fromString("c1f8d81c-dba3-402c-b1fe-c8789800218b"));
        var passengers=new ListTag();var p=new CompoundTag();p.putString("id","minecraft:pig");passengers.add(p);seat.put("Passengers",passengers);
        var input=new ListTag();input.add(seat);var before=input.copy();var output=StandaloneMigration.entities(input,false,id->id.equals("decorative_blocks:dummy_entity"));
        var expected=seat.copy();expected.putString("id","decorative_blocks:dummy_entity");assertEquals(expected,output.getCompound(0));assertEquals(before,input);
    }
    @Test void verifiedStaticSkullRetiresOnlyEmptyApexPayloadAndPreservesItsBlock() {
        var chunk=new CompoundTag();var sections=new ListTag();var section=new CompoundTag();section.putByte("Y",(byte)0);var states=new CompoundTag();var palette=new ListTag();var state=new CompoundTag();state.putString("Name","fantasyfurniture_bone:wither/skull");palette.add(state);states.put("palette",palette);section.put("block_states",states);sections.add(section);chunk.put("sections",sections);
        var entity=new CompoundTag();entity.putString("id","fantasyfurniture:decorations/bone_skull_blossoms");entity.put("ApexData",new CompoundTag());for(String axis:List.of("x","y","z"))entity.putInt(axis,0);
        var entities=new ListTag();entities.add(entity);chunk.put("block_entities",entities);
        var snapshot=new CompatibilitySnapshot(Set.of(),Map.of(),Map.of(),Set.of(),Map.of(),Map.of(),Set.of("fantasyfurniture_bone:wither/skull"));
        var original=chunk.copy();AuxiliaryBlockEntityMigration.migrate(chunk,snapshot);assertTrue(chunk.getList("block_entities",10).isEmpty());assertEquals(original.get("sections"),chunk.get("sections"));
        var blocked=original.copy();blocked.getList("block_entities",10).getCompound(0).getCompound("ApexData").putInt("unknown_saved_state",5);var before=blocked.copy();AuxiliaryBlockEntityMigration.migrate(blocked,snapshot);assertEquals(before,blocked);
    }
    @Test void exactEightAlloyEntitiesPreserveStockProvenanceAndUseNativePayloads() throws Exception {
        try(var in=new java.io.DataInputStream(getClass().getResourceAsStream("/retirement-blockers/ie-alloy-chunk.nbt"))) {
            var chunk=NbtIo.read(in,NbtAccounter.unlimitedHeap());int count=0;
            var snapshot=new CompatibilitySnapshot(Set.of(),Map.of(),Map.of(),Set.of("immersiveengineering:alloy_smelter_master","immersiveengineering:alloy_smelter_dummy"),Map.of());
            for(Tag raw:chunk.getList("block_entities",10)) {
                var entity=(CompoundTag)raw;if(!entity.getString("id").startsWith("immersiveengineering:alloysmelter_"))continue;
                count++;var before=entity.copy();ImmersiveAlloyMigration.convert(entity,"immersiveengineering:alloy_smelter",snapshot,id->true);
                assertEquals(before,entity.getCompound("blockmigrator:legacy_ie_alloy"));
                assertEquals(before.get("x"),entity.get("x"));assertEquals(before.get("y"),entity.get("y"));assertEquals(before.get("z"),entity.get("z"));
                if(entity.getString("id").endsWith("dummy"))assertArrayEquals(new int[]{before.getCompound("posInMultiblock").getInt("X"),before.getCompound("posInMultiblock").getInt("Y"),before.getCompound("posInMultiblock").getInt("Z")},entity.getIntArray("posInMB"));
                else {assertEquals(4,entity.getCompound("inventory").getInt("Size"));var stock=entity.getCompound("inventory").getList("Items",10);assertEquals(2,stock.size());assertEquals(10,stock.getCompound(0).getInt("count"));assertEquals(20,stock.getCompound(1).getInt("count"));assertEquals(Tag.TAG_INT,stock.getCompound(0).get("Slot").getId());assertEquals(1600,entity.getCompound("furnace").getInt("lastBurnTime"));assertEquals(entity.getCompound("inventory"),entity.getList("componentNBT",10).getCompound(0).getCompound("inventory"));}
                var blocked=before.copy();blocked.putInt("burnTime",-2);assertThrows(IllegalArgumentException.class,()->ImmersiveAlloyMigration.convert(blocked,"immersiveengineering:alloy_smelter",snapshot,id->true));assertEquals(-2,blocked.getInt("burnTime"));assertEquals(before.getString("id"),blocked.getString("id"));
            }
            assertEquals(8,count);
        }
    }
    @Test void unsupportedNpcAndUnknownCargoStayExplicitBlockersAndOriginalIsUntouched() {
        var list=new ListTag();list.add(entity("flashnpcs:npc"));var before=list.copy();
        assertThrows(IllegalArgumentException.class,()->TemplateEntityMigration.convert(list,CreateContraptionMigrationTest.rules(),id->false,id->false));assertEquals(before,list);
        var known=entity("minecraft:item");var item=new CompoundTag();item.putString("id","missing:stock");item.putInt("count",4);known.getCompound("nbt").put("Item",item);list.clear();list.add(known);before=list.copy();
        assertThrows(IllegalArgumentException.class,()->TemplateEntityMigration.convert(list,CreateContraptionMigrationTest.rules(),id->true,id->false));assertEquals(before,list);
    }
    @Test void retiredNestedCargoCannotBeDeletedByParentItemConversion() {
        var record=entity("minecraft:item");var parent=new CompoundTag();parent.putString("id","minecraft:bundle");parent.putInt("count",1);
        var cargo=new ListTag();var nested=new CompoundTag();nested.putString("id","tconstruct:pickaxe");nested.putInt("count",1);cargo.add(nested);
        var components=new CompoundTag();components.put("minecraft:bundle_contents",cargo);parent.put("components",components);record.getCompound("nbt").put("Item",parent);
        var list=new ListTag();list.add(record);var before=list.copy();
        assertThrows(IllegalArgumentException.class,()->TemplateEntityMigration.convert(list,CreateContraptionMigrationTest.rules(),id->true,id->true));assertEquals(before,list);
    }
    @Test void capturedCamouflageGeneratesOneEntityAtTheOneRealRecordAndKeepsGeometry() {
        var parsed=MigrationPackSchema.parse(new StringReader("""
            {"format_version":1,"id":"frame_one","version":1,"strict":true,"rules":[{"from":"legacy:one_frame","to":"minecraft:barrel","action":"migrate","migration_class":"SAFE_AUTO_VISUAL_CHANGE","metadata":{"camouflage_block":"minecraft:stone"}}]}
            """),"test");
        var compiled=MigrationPackCompiler.compile(List.of(parsed.pack()),Set.of(),0);assertTrue(compiled.errors().isEmpty());
        var source=TemplateFinalizerTest.template();source.getList("palette",10).getCompound(0).putString("Name","legacy:one_frame");var before=source.copy();
        var snapshot=new CompatibilitySnapshot(Set.of("minecraft:barrel"),Map.of("minecraft:barrel","minecraft:barrel"),Map.of(),Set.of("minecraft:barrel"),Map.of("minecraft:barrel","minecraft:barrel"));
        var converted=StructureTemplateMigration.convert(source,compiled.set(),snapshot);
        assertEquals(before,source);assertEquals(1,converted.getList("blocks",10).size());
        var block=converted.getList("blocks",10).getCompound(0);assertEquals(before.getList("blocks",10).getCompound(0).get("pos"),block.get("pos"));
        assertEquals("minecraft:barrel",block.getCompound("nbt").getString("id"));assertEquals("minecraft:stone",block.getCompound("nbt").getCompound("camo").getCompound("state").getString("Name"));
    }
}
