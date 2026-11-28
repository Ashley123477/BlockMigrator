package com.ashley.blockmigrator.migration.compat;
import com.google.gson.*;
import net.minecraft.nbt.*;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.*;
import java.io.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class ProtectorWorldCensusMigrationTest {
    @BeforeAll static void bootstrap(){com.ashley.blockmigrator.TestSupport.ensureBootstrapped();}
    static AABB box(CompoundTag e) {
        var o=e.getCompound("RegionOffset");var s=e.getCompound("RegionEdge");
        double x=e.getInt("x")+o.getInt("locX"),y=e.getInt("y")+o.getInt("locY"),z=e.getInt("z")+o.getInt("locZ");
        return new AABB(x,y,z,x+s.getInt("locX"),y+s.getInt("locY"),z+s.getInt("locZ"));
    }
    @Test void everyActualLegacyProtectorRetainsBoundsAndNongeometryData() throws Exception {
        var stream=getClass().getResourceAsStream("/protector-source-census.json");assertNotNull(stream);
        var rows=JsonParser.parseReader(new InputStreamReader(stream,java.nio.charset.StandardCharsets.UTF_8)).getAsJsonArray();
        assertEquals(1031,rows.size());int negatives=0,globals=0;
        var keys=new HashSet<String>();
        for(var row:rows) {
            var r=row.getAsJsonObject();assertTrue(keys.add(r.get("key").getAsString()));
            var e=NbtIo.read(new DataInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(r.get("nbt").getAsString()))),NbtAccounter.unlimitedHeap());
            var old=e.copy();var bounds=box(old);if(e.getBoolean("Global"))globals++;
            var chunk=CityPreservationTest.chunk(e,"cplots:region_protector");chunk.getList("sections",10).getCompound(0).putByte("Y",(byte)Math.floorDiv(e.getInt("y"),16));
            var snapshot=CityPreservationTest.target("cplots:region_protector","cplots:region_protector");
            var outcome=AuxiliaryBlockEntityMigration.migrate(chunk,snapshot);assertTrue(outcome.changed(),r+":"+outcome.warnings());
            var converted=CityPreservationTest.get(chunk);assertEquals(bounds,box(converted),r.toString());
            if(converted.contains("CPlotsOriginalGeometry"))negatives++;
            var rest=converted.copy();for(var t:List.of(old,rest))for(String k:List.of("id","RegionOffset","RegionEdge","CPlotsOriginalGeometry"))t.remove(k);
            assertEquals(old,rest,"Changed metadata "+r.get("key"));
            for(double x:new double[]{bounds.minX-0.5,bounds.minX,bounds.minX+0.5,bounds.maxX-0.5,bounds.maxX,bounds.maxX+0.5})
                for(double y:new double[]{bounds.minY-0.5,bounds.minY,bounds.minY+0.5,bounds.maxY-0.5,bounds.maxY,bounds.maxY+0.5})
                    for(double z:new double[]{bounds.minZ-0.5,bounds.minZ,bounds.minZ+0.5,bounds.maxZ-0.5,bounds.maxZ,bounds.maxZ+0.5})assertEquals(bounds.contains(x,y,z),box(converted).contains(x,y,z));
            var once=chunk.copy();AuxiliaryBlockEntityMigration.migrate(chunk,snapshot);assertEquals(once,chunk);
        }
        assertEquals(1,negatives);assertEquals(1,globals);
    }
}
