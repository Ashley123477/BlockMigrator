package com.ashley.blockmigrator.migration.compat;

import net.minecraft.nbt.TagParser;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class MineGeneratorLegacyMigrationTest {
    @Test void verifiedLegacyMineGeometryAndShellBecomeCplotsFieldsWithoutLosingEvidence() throws Exception {
        var mine = TagParser.parseTag("{RegionOffset:{locX:1,locY:4,locZ:1},RegionEdge:{locX:23,locY:14,locZ:23},HasOuterLayer:1b,Time:4435}");
        var original = mine.copy();
        MineGeneratorLegacyMigration.convert(mine);
        assertEquals(1, mine.getInt("RegionOffsetX")); assertEquals(4, mine.getInt("RegionOffsetY"));
        assertEquals(23, mine.getInt("RegionSizeX")); assertEquals(14, mine.getInt("RegionSizeY"));
        assertEquals(23, mine.getInt("RegionSizeZ")); assertTrue(mine.getBoolean("OuterLayer"));
        for (String key : original.getAllKeys()) assertEquals(original.get(key), mine.get(key));
        var converted = mine.copy(); MineGeneratorLegacyMigration.convert(mine); assertEquals(converted, mine);
    }
    @Test void modernSettingsTakePrecedenceOverLegacyBackups() throws Exception {
        var mine = TagParser.parseTag("{RegionSizeX:8,RegionSizeY:1,RegionSizeZ:1,RegionEdge:{locX:23,locY:14,locZ:23},OuterLayer:0b,HasOuterLayer:1b}");
        var before = mine.copy(); MineGeneratorLegacyMigration.convert(mine); assertEquals(before, mine);
    }
    @Test void malformedLegacyVectorDoesNotPartiallyChangeGeometry() throws Exception {
        var mine = TagParser.parseTag("{RegionOffset:{locX:1,locY:4,locZ:1},RegionEdge:{locX:23,locY:\"bad\",locZ:23},HasOuterLayer:1b}");
        var before = mine.copy(); assertThrows(IllegalArgumentException.class, () -> MineGeneratorLegacyMigration.convert(mine));
        assertEquals(before, mine);
    }
    @Test void invalidShellOrSelectedGeometryRejectRatherThanDefault() throws Exception {
        for (String text : new String[]{"{RegionSizeX:8,RegionEdge:{locX:1,locY:\"bad\",locZ:1}}", "{HasOuterLayer:2b}", "{OuterLayer:2b,HasOuterLayer:1b}", "{OuterLayer:\"bad\",HasOuterLayer:1b}", "{RegionEdge:{locX:1,locY:-1,locZ:1}}"}) {
            var mine = TagParser.parseTag(text); var before = mine.copy();
            assertThrows(IllegalArgumentException.class, () -> MineGeneratorLegacyMigration.convert(mine)); assertEquals(before, mine);
        }
    }
    @Test void mixedModernAxesKeepZeroAndFalseAndOnlyFillMissingAxes()throws Exception {
        var mine=TagParser.parseTag("{RegionOffsetX:0,RegionOffset:{locX:99,locY:-4,locZ:7},RegionSizeY:0,RegionEdge:{locX:23,locY:99,locZ:5},OuterLayer:0b,HasOuterLayer:1b}");
        MineGeneratorLegacyMigration.convert(mine);
        assertEquals(0,mine.getInt("RegionOffsetX"));assertEquals(-4,mine.getInt("RegionOffsetY"));assertEquals(7,mine.getInt("RegionOffsetZ"));
        assertEquals(23,mine.getInt("RegionSizeX"));assertEquals(0,mine.getInt("RegionSizeY"));assertEquals(5,mine.getInt("RegionSizeZ"));assertFalse(mine.getBoolean("OuterLayer"));
        var once=mine.copy();MineGeneratorLegacyMigration.convert(mine);assertEquals(once,mine);
    }
    @Test void obsoleteMalformedFieldsDoNotOverrideCompleteModernValues()throws Exception {
        var mine=TagParser.parseTag("{RegionOffsetX:0,RegionOffsetY:-2,RegionOffsetZ:3,RegionOffset:\"obsolete\",RegionSizeX:0,RegionSizeY:4,RegionSizeZ:7,RegionEdge:\"obsolete\",OuterLayer:0b,HasOuterLayer:2b}");
        var before=mine.copy();MineGeneratorLegacyMigration.convert(mine);assertEquals(before,mine);
    }
    @Test void all34CopiedMineGeometriesPreserveExactExclusiveBoundsAndShell()throws Exception {
        try(var stream=getClass().getResourceAsStream("/mines/original-geometry.json")) {
            var rows=com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(stream,java.nio.charset.StandardCharsets.UTF_8)).getAsJsonArray();
            assertEquals(34,rows.size());
            for(var row:rows) {
                var json=row.getAsJsonObject().getAsJsonObject("entity");var mine=TagParser.parseTag(json.toString());
                mine.putBoolean("HasOuterLayer",json.get("HasOuterLayer").getAsInt()!=0);var original=mine.copy();
                MineGeneratorLegacyMigration.convert(mine);
                for(String axis:new String[]{"X","Y","Z"}) {
                    int start=original.getInt(axis.toLowerCase())+original.getCompound("RegionOffset").getInt("loc"+axis);
                    int size=original.getCompound("RegionEdge").getInt("loc"+axis);
                    assertEquals(start,mine.getInt(axis.toLowerCase())+mine.getInt("RegionOffset"+axis));
                    assertEquals(start+size,mine.getInt(axis.toLowerCase())+mine.getInt("RegionOffset"+axis)+mine.getInt("RegionSize"+axis));
                }
                assertEquals(original.getBoolean("HasOuterLayer"),mine.getBoolean("OuterLayer"));
                var once=mine.copy();MineGeneratorLegacyMigration.convert(mine);assertEquals(once,mine);
            }
        }
    }
    @Test void malformedMineGeometryStopsTheChunkBeforePaletteOrInventoryChanges()throws Exception {
        com.ashley.blockmigrator.TestSupport.ensureBootstrapped();
        var mine=CityPreservationTest.entity("calemicrime:mine_generator");mine.put("RegionEdge",TagParser.parseTag("{locX:23,locY:\"invalid\",locZ:23}"));
        var chunk=CityPreservationTest.chunk(mine,"cplots:mine_generator");var before=chunk.copy();
        var set=com.ashley.blockmigrator.migration.compile.MigrationPackCompiler.compile(java.util.List.of(),java.util.Set.of(),0).set();
        var result=ChunkMigration.migrateChunk("minecraft:overworld",0,0,chunk,set,set.statistics(),set.statistics().encounters(),null,false,CityPreservationTest.target("cplots:mine_generator","cplots:mine_generator"));
        assertTrue(result.aborted());assertFalse(result.changed());assertEquals(before,chunk);assertFalse(result.errors().isEmpty());
    }
    @Test void exportTypedCopiedEntitiesAfterGeometryAndInventoryConversionForCplotsValidation()throws Exception {
        com.ashley.blockmigrator.TestSupport.ensureBootstrapped();
        var directory=java.nio.file.Path.of("reports/mine-generator-contract");java.nio.file.Files.createDirectories(directory);
        String[] names={"shell","negative-offset"};int[][] positions={{-299,70,-343},{-193,79,-199}};
        for(int index=0;index<names.length;index++) {
            try(var input=new java.io.DataInputStream(getClass().getResourceAsStream("/mines/"+names[index]+"-source-chunk.nbt"))) {
                var chunk=net.minecraft.nbt.NbtIo.read(input);net.minecraft.nbt.CompoundTag original=null;
                for(var raw:chunk.getList("block_entities",10)) {
                    var entity=(net.minecraft.nbt.CompoundTag)raw;
                    if(entity.getString("id").equals("calemicrime:mine_generator")&&entity.getInt("x")==positions[index][0]&&entity.getInt("y")==positions[index][1]&&entity.getInt("z")==positions[index][2])original=entity.copy();
                }
                assertNotNull(original);var converted=original.copy();MineGeneratorLegacyMigration.convert(converted);
                RecoveryInventoryMigration.inventory(converted,null,false);converted.putString("id","cplots:mine_generator");
                var before=original.getList("Items",10);var after=converted.getList("Items",10);assertEquals(before.size(),after.size());
                for(int slot=0;slot<before.size();slot++) {
                    assertEquals(before.getCompound(slot).getInt("Slot"),after.getCompound(slot).getInt("Slot"));
                    assertEquals(before.getCompound(slot).getInt("Count"),after.getCompound(slot).getInt("count"));
                }
                var once=converted.copy();MineGeneratorLegacyMigration.convert(converted);RecoveryInventoryMigration.inventory(converted,null,false);assertEquals(once,converted);
                java.nio.file.Files.writeString(directory.resolve(names[index]+"-before.snbt"),original.toString());
                java.nio.file.Files.writeString(directory.resolve(names[index]+"-after.snbt"),converted.toString());
                try(var output=new java.io.DataOutputStream(java.nio.file.Files.newOutputStream(directory.resolve(names[index]+"-after.nbt")))){net.minecraft.nbt.NbtIo.write(converted,output);}
            }
        }
    }
}
