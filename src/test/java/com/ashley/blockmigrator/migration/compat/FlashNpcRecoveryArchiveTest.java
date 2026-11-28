package com.ashley.blockmigrator.migration.compat;

import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FlashNpcRecoveryArchiveTest {
    @org.junit.jupiter.api.BeforeAll static void setup(){com.ashley.blockmigrator.TestSupport.ensureBootstrapped();}
    @Test void laterItemPassesPreserveArchivedLegacyStacksWhileConvertingLiveNeighbours() {
        var root=new CompoundTag();var recovery=new CompoundTag();var source=new CompoundTag();
        var archived=new ListTag();archived.add(CityPreservationTest.item("delightful:jelly_bottle",12,7));
        archived.add(CityPreservationTest.item("thermal:satchel",1,0));source.put("HandItems",archived);
        recovery.put("source",source);recovery.putString("dialogueReference","harrypowell");
        var persistent=new CompoundTag();persistent.put("crimeadditions:flashnpc",recovery);root.put("NeoForgeData",persistent);
        var live=new ListTag();live.add(CityPreservationTest.item("delightful:jelly_bottle",3,2));
        live.add(CityPreservationTest.item("thermal:raw_tin",5,3));root.put("Items",live);
        var original=recovery.copy();
        var chunk=new CompoundTag();var entities=new ListTag();entities.add(root);chunk.put("block_entities",entities);
        DelightfulItemMigration.migrate(chunk,id->true);root=chunk.getList("block_entities",10).getCompound(0);
        ApprovedItemMigration.migrate(root,id->true,id->true);
        assertEquals(original,root.getCompound("NeoForgeData").getCompound("crimeadditions:flashnpc"));
        assertEquals("delightful:jam_jar",root.getList("Items",10).getCompound(0).getString("id"));
        assertEquals("mekanism:raw_tin",root.getList("Items",10).getCompound(1).getString("id"));
        assertEquals(12,root.getCompound("NeoForgeData").getCompound("crimeadditions:flashnpc").getCompound("source").getList("HandItems",10).getCompound(0).getInt("Count"));
    }
}
