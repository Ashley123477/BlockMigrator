package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.TestSupport;
import com.ashley.blockmigrator.migration.palette.PaletteRepacker;
import com.google.gson.JsonParser;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class GeometryRepairTest {
    @BeforeAll static void boot(){TestSupport.ensureBootstrapped();}
    private static com.google.gson.JsonObject row(){return JsonParser.parseString("{\"position\":[0,0,0],\"source\":{\"Name\":\"createdeco:cast_iron_catwalk\",\"Properties\":{\"bottom\":\"true\",\"north\":\"true\",\"east\":\"false\",\"south\":\"false\",\"west\":\"true\",\"waterlogged\":\"false\"}}}").getAsJsonObject();}
    private static CompoundTag chunk(int size){
        var chunk=new CompoundTag();var section=new CompoundTag();section.putByte("Y",(byte)0);var bs=new CompoundTag();var palette=new ListTag();
        for(int i=0;i<size;i++){var state=new CompoundTag();state.putString("Name",i==0?"createdeco:industrial_iron_catwalk":"minecraft:block_"+i);var props=new CompoundTag();if(i==0){props.putString("bottom","false");props.putString("waterlogged","true");}state.put("Properties",props);palette.add(state);}
        bs.put("palette",palette);if(size>1){int[] indices=new int[4096];java.util.Arrays.fill(indices,size-1);indices[0]=0;bs.putLongArray("data",PaletteRepacker.pack(indices,Math.max(4,PaletteRepacker.ceilLog2(size))));}
        section.put("block_states",bs);var sections=new ListTag();sections.add(section);chunk.put("sections",sections);
        var entities=new ListTag();var entity=new CompoundTag();entity.putString("id","framedblocks:framed_tile");entity.putString("camo","unchanged sentinel");entities.add(entity);chunk.put("block_entities",entities);return chunk;
    }
    @Test void repairsOnePositionAcrossPaletteBitWidthBoundaryAndPreservesNeighboursAndEntities(){
        var chunk=chunk(16);var beforeEntities=chunk.get("block_entities").copy();var bs=chunk.getList("sections",10).getCompound(0).getCompound("block_states");
        assertEquals("repaired",GeometryStartup.repairBlock(chunk,row()));assertEquals(17,bs.getList("palette",10).size());
        var indices=PaletteRepacker.unpack(bs.getLongArray("data"),5);assertEquals(16,indices[0]);for(int i=1;i<4096;i++)assertEquals(15,indices[i]);
        var state=bs.getList("palette",10).getCompound(16);assertEquals("crimeadditions:legacy_industrial_iron_catwalk",state.getString("Name"));assertEquals("true",state.getCompound("Properties").getString("bottom"));assertEquals("true",state.getCompound("Properties").getString("west"));assertEquals("true",state.getCompound("Properties").getString("waterlogged"));assertEquals(beforeEntities,chunk.get("block_entities"));
        var once=chunk.copy();assertEquals("different_block_preserved",GeometryStartup.repairBlock(chunk,row()));assertEquals(once,chunk);
    }
    @Test void skipsReplacementBlocksAndLeavesLegacyStatesForNormalMigration(){
        var chunk=chunk(1);var state=chunk.getList("sections",10).getCompound(0).getCompound("block_states").getList("palette",10).getCompound(0);state.putString("Name","minecraft:diamond_block");var before=chunk.copy();
        assertEquals("different_block_preserved",GeometryStartup.repairBlock(chunk,row()));assertEquals(before,chunk);
        state.putString("Name","createdeco:industrial_iron_catwalk");state.getCompound("Properties").putString("north","true");before=chunk.copy();
        assertEquals("legacy_state_for_normal_migration",GeometryStartup.repairBlock(chunk,row()));assertEquals(before,chunk);
    }
}
