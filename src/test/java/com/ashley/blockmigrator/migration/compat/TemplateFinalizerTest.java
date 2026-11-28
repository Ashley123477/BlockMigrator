package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.TestSupport;
import java.nio.file.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.core.registries.BuiltInRegistries;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class TemplateFinalizerTest {
    @TempDir Path world;
    @BeforeAll static void setup(){TestSupport.ensureBootstrapped();}
    static CompoundTag template() {
        var nbt=new CompoundTag();var palette=new ListTag();var state=new CompoundTag();state.putString("Name","createdeco:cast_iron_sheet_stairs");palette.add(state);nbt.put("palette",palette);
        var blocks=new ListTag();var block=new CompoundTag();block.putInt("state",0);var pos=new ListTag();for(int i=0;i<3;i++)pos.add(IntTag.valueOf(0));block.put("pos",pos);blocks.add(block);nbt.put("blocks",blocks);
        var size=new ListTag();for(int i=0;i<3;i++)size.add(IntTag.valueOf(1));nbt.put("size",size);nbt.put("entities",new ListTag());return nbt;
    }
    Path write(String name,CompoundTag nbt)throws Exception {
        Path file=world.resolve("generated/cplots/structures/plots/multiworld/city/"+name+".nbt");Files.createDirectories(file.getParent());NbtIo.writeCompressed(nbt,file);return file;
    }
    @Test void previewIsReadOnlyAndApplyCreatesVerifiedBackupAndStandaloneReadableFile()throws Exception {
        var file=write("plot",template());var original=Files.readAllBytes(file);var set=CreateContraptionMigrationTest.rules();
        var preview=TemplateFinalizer.run(world,set,n->n,false);assertEquals(1,preview.changed());assertNull(preview.backup());assertArrayEquals(original,Files.readAllBytes(file));
        var result=TemplateFinalizer.run(world,set,n->n,true);assertEquals(1,result.changed());
        assertArrayEquals(original,Files.readAllBytes(result.backup().resolve(world.relativize(file))));
        var output=NbtIo.readCompressed(file,NbtAccounter.unlimitedHeap());assertEquals("minecraft:stone_stairs",output.getList("palette",10).getCompound(0).getString("Name"));
        // Decode directly with vanilla, with no BlockMigrator hook or original names.
        var vanilla=new StructureTemplate();vanilla.load(BuiltInRegistries.BLOCK.asLookup(),output);assertEquals(1,vanilla.getSize().getX());
        assertEquals(0,TemplateFinalizer.run(world,set,n->n,true).changed());
    }
    @Test void unsupportedLaterTemplateAbortsBeforeAnyEarlierFileIsChanged()throws Exception {
        var file=write("a-valid",template());var original=Files.readAllBytes(file);var invalid=template();invalid.put("palettes",new ListTag());write("z-unsupported",invalid);
        assertThrows(IllegalArgumentException.class,()->TemplateFinalizer.run(world,CreateContraptionMigrationTest.rules(),n->n,true));
        assertArrayEquals(original,Files.readAllBytes(file));assertFalse(Files.exists(world.resolve("blockmigrator-finalization")));
    }
    @Test void entityBearingTemplatesRequireReviewAndOriginalWorldPathIsProtected()throws Exception {
        var invalid=template();var entities=new ListTag();entities.add(new CompoundTag());invalid.put("entities",entities);write("entity-plot",invalid);
        assertThrows(IllegalArgumentException.class,()->TemplateFinalizer.run(world,CreateContraptionMigrationTest.rules(),n->n,true));
        assertThrows(java.io.IOException.class,()->TemplateFinalizer.run(world.resolve("Server Files 1.18.2/world"),CreateContraptionMigrationTest.rules(),n->n,true));
    }
    @Test void unresolvedItemCannotBeCommittedToAnOtherwiseConvertedTemplate()throws Exception {
        var nbt=template();var item=new CompoundTag();item.putString("id","missingmod:lost_item");item.putInt("count",3);nbt.put("custom_inventory",item);
        var file=write("unresolved-item",nbt);var original=Files.readAllBytes(file);
        assertThrows(IllegalArgumentException.class,()->TemplateFinalizer.run(world,CreateContraptionMigrationTest.rules(),n->n,true));
        assertArrayEquals(original,Files.readAllBytes(file));
    }
}
