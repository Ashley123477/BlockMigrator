package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.TestSupport;
import java.util.Map;
import java.util.Set;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StructureTemplateMigrationTest {
    @Test void plotResetTemplatePreservesPositionAndCargoWithoutChangingSource() {
        TestSupport.ensureBootstrapped();
        var train=CreateContraptionMigrationTest.source();
        var source=new CompoundTag();
        source.put("palette",train.getCompound("Blocks").getList("Palette",10).copy());
        source.putString("author","City plot backup");
        var blocks=new ListTag();
        for(Tag raw:train.getCompound("Blocks").getList("BlockList",10)) {
            var captured=(CompoundTag)raw;var block=new CompoundTag();
            block.putInt("state",captured.getInt("State"));
            var pos=new ListTag();pos.add(IntTag.valueOf(2));pos.add(IntTag.valueOf(4));pos.add(IntTag.valueOf(6));block.put("pos",pos);
            if(captured.contains("Data",10))block.put("nbt",captured.getCompound("Data").copy());
            blocks.add(block);
        }
        source.put("blocks",blocks);var before=source.copy();
        var snapshot=new CompatibilitySnapshot(Set.of(),Map.of(),Map.of());
        var converted=StructureTemplateMigration.convert(source,CreateContraptionMigrationTest.rules(),snapshot);
        assertEquals(before,source);
        assertEquals("minecraft:stone_stairs",converted.getList("palette",10).getCompound(0).getString("Name"));
        assertEquals("City plot backup",converted.getString("author"));
        var expectedCargo=blocks.getCompound(2).copy();InventoryItemStackMigration.migrate(expectedCargo);
        assertEquals(expectedCargo,converted.getList("blocks",10).getCompound(2));
        assertEquals(blocks.getCompound(0).get("pos"),converted.getList("blocks",10).getCompound(0).get("pos"));
        assertFalse(converted.getList("blocks",10).getCompound(0).contains("State"));
        assertEquals(converted,StructureTemplateMigration.convert(converted,CreateContraptionMigrationTest.rules(),snapshot));
    }
}
