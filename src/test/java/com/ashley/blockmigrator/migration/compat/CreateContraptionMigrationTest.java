package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.TestSupport;
import com.ashley.blockmigrator.migration.compile.*;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema;
import java.io.StringReader;
import java.util.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class CreateContraptionMigrationTest {
    @BeforeAll static void setup(){TestSupport.ensureBootstrapped();}
    static CompiledMigrationSet rules() {
        var parsed=MigrationPackSchema.parse(new StringReader("""
            {"format_version":1,"id":"train_test","version":1,"strict":true,"rules":[
             {"from":"createdeco:cast_iron_sheet_stairs","to":"minecraft:stone_stairs","action":"migrate","migration_class":"SAFE_AUTO_VISUAL_CHANGE"},
             {"from":"legacy:barrel","to":"minecraft:barrel","action":"migrate","migration_class":"SAFE_AUTO_VISUAL_CHANGE"}]}
            """),"test");
        var result=MigrationPackCompiler.compile(List.of(parsed.pack()),Set.of(),0);
        assertTrue(result.errors().isEmpty(),result.errors().toString());return result.set();
    }
    static CompoundTag source() {
        var c=new CompoundTag();c.putString("Type","create:carriage");c.putLong("TrainIdentity",12345);
        var blocks=new CompoundTag();var p=new ListTag();
        var stairs=new CompoundTag();stairs.putString("Name","createdeco:cast_iron_sheet_stairs");
        var props=new CompoundTag();props.putString("facing","west");props.putString("half","top");props.putString("shape","outer_left");props.putString("waterlogged","true");stairs.put("Properties",props);
        p.add(stairs);var barrel=new CompoundTag();barrel.putString("Name","minecraft:barrel");p.add(barrel);blocks.put("Palette",p);
        var list=new ListTag();
        for(int i=0;i<3;i++){var entry=new CompoundTag();entry.putLong("Pos",-100-i);entry.putInt("State",i==2?1:0);entry.putString("UnknownFutureField","retain");list.add(entry);}
        var data=CityPreservationTest.entity("minecraft:barrel");data.remove("x");data.remove("y");data.remove("z");data.putString("CustomName","\"Freight\"");
        var inventory=new ListTag();inventory.add(CityPreservationTest.item("minecraft:diamond",19,7));data.put("Items",inventory);list.getCompound(2).put("Data",data);
        blocks.put("BlockList",list);c.put("Blocks",blocks);
        var seats=new ListTag();var seat=new CompoundTag();seat.putInt("X",-3);seats.add(seat);c.put("Seats",seats);return c;
    }
    @Test void palettedTrainPreservesGeometryPropertiesCargoAndIdentityAndIsIdempotent() {
        var original=source();var snapshot=new CompatibilitySnapshot(Set.of(),Map.of(),Map.of());
        var converted=CreateContraptionMigration.contraption(original,rules(),snapshot);
        assertEquals("createdeco:cast_iron_sheet_stairs",original.getCompound("Blocks").getList("Palette",10).getCompound(0).getString("Name"));
        var palette=converted.getCompound("Blocks").getList("Palette",10);assertEquals(2,palette.size());
        assertEquals("minecraft:stone_stairs",palette.getCompound(0).getString("Name"));
        assertEquals(original.getCompound("Blocks").getList("Palette",10).getCompound(0).getCompound("Properties"),palette.getCompound(0).getCompound("Properties"));
        var list=converted.getCompound("Blocks").getList("BlockList",10);assertEquals(3,list.size());
        for(int i=0;i<3;i++){assertEquals(-100-i,list.getCompound(i).getLong("Pos"));assertEquals("retain",list.getCompound(i).getString("UnknownFutureField"));}
        assertEquals(original.getList("Seats",10),converted.getList("Seats",10));assertEquals(12345,converted.getLong("TrainIdentity"));
        var expectedCargo=original.getCompound("Blocks").getList("BlockList",10).getCompound(2).getCompound("Data").copy();InventoryItemStackMigration.migrate(expectedCargo);
        assertEquals(expectedCargo,list.getCompound(2).getCompound("Data"));
        assertEquals(converted,CreateContraptionMigration.contraption(converted,rules(),snapshot));
    }
    @Test void legacyListAndNestedSavedCarriageUseSameMapping() {
        var c=source();var entry=new CompoundTag();entry.put("State",c.getCompound("Blocks").getList("Palette",10).getCompound(0).copy());entry.putInt("X",-5);var list=new ListTag();list.add(entry);c.put("Blocks",list);
        var root=new CompoundTag();var entity=new CompoundTag();entity.put("Contraption",c);root.put("Entity",entity);
        var migrated=CreateContraptionMigration.tree(root,rules(),new CompatibilitySnapshot(Set.of(),Map.of(),Map.of()));
        var block=migrated.getCompound("Entity").getCompound("Contraption").getList("Blocks",10).getCompound(0);
        assertEquals(-5,block.getInt("X"));assertEquals("minecraft:stone_stairs",block.getCompound("State").getString("Name"));
    }
    @Test void malformedPaletteRejectsWithoutMutatingInput() {
        var c=source();c.getCompound("Blocks").getList("BlockList",10).getCompound(1).putInt("State",999);var before=c.copy();
        assertThrows(IllegalArgumentException.class,()->CreateContraptionMigration.contraption(c,rules(),new CompatibilitySnapshot(Set.of(),Map.of(),Map.of())));
        assertEquals(before,c);
    }
    @Test void plotEntitiesMoveOnlyWithVerifiedCplotsBlockAndRetainRentAndMineState() {
        for(String path:List.of("mine_generator","rent_acceptor","region_protector")) {
            var e=CityPreservationTest.entity("calemicrime:"+path);e.putString("FileKey","plot_1");e.putLong("LastRentRefreshTime",12);e.putLong("SystemTime",15);
            e.putInt("RegionSizeX",32);e.putInt("RegionOffsetZ",-16);var team=UUID.randomUUID();e.putUUID("ResidentTeam",team);
            if(path.equals("mine_generator")){var items=new ListTag();items.add(CityPreservationTest.item("tconstruct:cobalt_ore",37,4));e.put("Items",items);}
            if(path.equals("region_protector")) { var offset=new CompoundTag(); var size=new CompoundTag(); for(String axis:List.of("X","Y","Z")) { offset.putInt("loc"+axis,0);size.putInt("loc"+axis,1); } e.put("RegionOffset",offset);e.put("RegionEdge",size); }
            var chunk=CityPreservationTest.chunk(e,"cplots:"+path);
            var result=AuxiliaryBlockEntityMigration.migrate(chunk,CityPreservationTest.target("cplots:"+path,"cplots:"+path));
            assertTrue(result.changed());var out=CityPreservationTest.get(chunk);assertEquals("cplots:"+path,out.getString("id"));
            assertEquals(team,out.getUUID("ResidentTeam"));assertEquals("plot_1",out.getString("FileKey"));assertEquals(32,out.getInt("RegionSizeX"));assertEquals(-16,out.getInt("RegionOffsetZ"));assertEquals(12,out.getLong("LastRentRefreshTime"));
            if(path.equals("mine_generator")){var item=out.getList("Items",10).getCompound(0);assertEquals("minecraft:stone",item.getString("id"));assertEquals(37,item.getInt("count"));assertEquals(4,item.getInt("Slot"));}
        }
    }
}
