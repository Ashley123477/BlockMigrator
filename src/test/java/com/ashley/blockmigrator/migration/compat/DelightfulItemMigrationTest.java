package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.TestSupport;
import java.util.List;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DelightfulItemMigrationTest {
    @BeforeAll static void setup(){TestSupport.ensureBootstrapped();}
    @Test void nestedLegacyItemsKeepCountsSlotsAndUnrelatedStacksAndAreIdempotent() {
        var entity=CityPreservationTest.entity("minecraft:chest");var inventory=new ListTag();
        inventory.add(CityPreservationTest.item("delightful:jelly_bottle",12,7));
        inventory.add(CityPreservationTest.item("delightful:acorn",3,9));
        inventory.add(CityPreservationTest.item("minecraft:diamond",5,10));entity.put("Items",inventory);
        var chunk=CityPreservationTest.chunk(entity,"minecraft:chest");var original=chunk.copy();
        var result=DelightfulItemMigration.migrate(chunk,id->true);
        assertEquals(2,result.items());assertTrue(result.warnings().isEmpty());
        var items=CityPreservationTest.get(chunk).getList("Items",10);
        assertEquals("delightful:jam_jar",items.getCompound(0).getString("id"));
        assertEquals(12,items.getCompound(0).getInt("count"));assertEquals(7,items.getCompound(0).getInt("Slot"));
        assertEquals("delightful:acorn",items.getCompound(1).getString("id"));assertEquals(3,items.getCompound(1).getInt("count"));
        assertEquals(inventory.getCompound(2),items.getCompound(2));
        assertEquals("delightful:jelly_bottle",CityPreservationTest.get(original).getList("Items",10).getCompound(0).getString("id"));
        var after=chunk.copy();assertEquals(0,DelightfulItemMigration.migrate(chunk,id->true).items());assertEquals(after,chunk);
    }
    @Test void missingSuccessorsAreReportedWithoutMutatingSavedData() {
        var entity=CityPreservationTest.entity("minecraft:chest");var items=new ListTag();
        for(String id:List.of("delightful:pizza","delightful:deorum_knife","delightful:jelly_bottle"))items.add(CityPreservationTest.item(id,1,0));
        entity.put("Items",items);var chunk=CityPreservationTest.chunk(entity,"minecraft:chest");var original=chunk.copy();
        var result=DelightfulItemMigration.migrate(chunk,id->false);
        assertEquals(0,result.items());assertEquals(3,result.warnings().size());assertEquals(original,chunk);
    }
}
