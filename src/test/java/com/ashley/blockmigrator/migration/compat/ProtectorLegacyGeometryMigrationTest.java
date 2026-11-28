package com.ashley.blockmigrator.migration.compat;
import net.minecraft.nbt.TagParser;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ProtectorLegacyGeometryMigrationTest {
    @org.junit.jupiter.api.BeforeAll static void bootstrap() { com.ashley.blockmigrator.TestSupport.ensureBootstrapped(); }
    @Test void freshChunkMigrationNormalizesBeforeRenaming() throws Exception {
        var e=TagParser.parseTag("{id:\"calemicrime:region_protector\",x:-622,y:101,z:-612,RegionOffset:{locX:-5,locY:2,locZ:8},RegionEdge:{locX:6,locY:1,locZ:-7},Priority:10,Global:0b,regionType:0,RegionRuleSet:{Rule2:1b}}");
        var chunk=CityPreservationTest.chunk(e,"cplots:region_protector");chunk.getList("sections",10).getCompound(0).putByte("Y",(byte)6);
        var snapshot=CityPreservationTest.target("cplots:region_protector","cplots:region_protector");
        var outcome=AuxiliaryBlockEntityMigration.migrate(chunk,snapshot);
        assertTrue(outcome.changed(),outcome.warnings().toString());var out=CityPreservationTest.get(chunk);
        assertEquals("cplots:region_protector",out.getString("id"));assertEquals(1,out.getCompound("RegionOffset").getInt("locZ"));assertEquals(7,out.getCompound("RegionEdge").getInt("locZ"));
        var once=chunk.copy();AuxiliaryBlockEntityMigration.migrate(chunk,snapshot);assertEquals(once,chunk);
    }
    @Test void exactCrash() throws Exception {
        var e=TagParser.parseTag("{x:-622,y:101,z:-612,RegionOffset:{locX:-5,locY:2,locZ:8},RegionEdge:{locX:6,locY:1,locZ:-7},Priority:10,Global:0b,regionType:0,RegionRuleSet:{Rule2:1b}}");
        var before=e.copy();ProtectorLegacyGeometryMigration.convert(e);
        assertEquals(1,e.getCompound("RegionOffset").getInt("locZ"));assertEquals(7,e.getCompound("RegionEdge").getInt("locZ"));
        assertEquals(before.getCompound("RegionEdge"),e.getCompound("CPlotsOriginalGeometry").getCompound("RegionEdge"));
        assertEquals(before.get("RegionRuleSet"),e.get("RegionRuleSet"));
        var once=e.copy();ProtectorLegacyGeometryMigration.convert(e);assertEquals(once,e);
    }
    @Test void allSignsZeroGlobalAndBoundaries() throws Exception {
        for(int x:new int[]{-6,0,6})for(int y:new int[]{-1,0,1})for(int z:new int[]{-7,0,7})for(boolean global:new boolean[]{false,true}) {
            var e=TagParser.parseTag("{x:-622,y:101,z:-612,RegionOffset:{locX:-5,locY:2,locZ:8},RegionEdge:{locX:"+x+",locY:"+y+",locZ:"+z+"}}");e.putBoolean("Global",global);
            AABB old=new AABB(-627,103,-604,-627+x,103+y,-604+z);ProtectorLegacyGeometryMigration.convert(e);
            var o=e.getCompound("RegionOffset");var s=e.getCompound("RegionEdge");AABB now=new AABB(-622+o.getInt("locX"),101+o.getInt("locY"),-612+o.getInt("locZ"),-622+o.getInt("locX")+s.getInt("locX"),101+o.getInt("locY")+s.getInt("locY"),-612+o.getInt("locZ")+s.getInt("locZ"));
            assertEquals(old,now);assertEquals(global,e.getBoolean("Global"));
            for(double a=old.minX-1;a<=old.maxX+1;a+=0.5)for(double b=old.minY-1;b<=old.maxY+1;b+=0.5)for(double c=old.minZ-1;c<=old.maxZ+1;c+=0.5)assertEquals(global||old.contains(a,b,c),global||now.contains(a,b,c));
        }
    }
    @Test void malformedRetainedWithoutPartialChanges() throws Exception {
        for(String text:new String[]{"{x:0,y:0,z:0,RegionOffset:{locX:1,locY:0,locZ:0},RegionEdge:{locX:-1,locY:\"bad\",locZ:1}}","{x:1,y:0,z:0,RegionOffset:{locX:2147483647,locY:0,locZ:0},RegionEdge:{locX:1,locY:1,locZ:1}}"}) {
            var e=TagParser.parseTag(text);var before=e.copy();assertThrows(RuntimeException.class,()->ProtectorLegacyGeometryMigration.convert(e));assertEquals(before,e);
        }
    }
    @Test void validButUnrepresentableCanonicalExtentsRetainSignedProtection() throws Exception {
        for(String text:new String[]{"{x:0,y:0,z:0,RegionOffset:{locX:0,locY:0,locZ:0},RegionEdge:{locX:-2147483648,locY:1,locZ:1}}","{x:1,y:0,z:0,RegionOffset:{locX:-2147483648,locY:0,locZ:0},RegionEdge:{locX:-1,locY:1,locZ:1}}"}) {
            var e=TagParser.parseTag(text);var before=e.copy();ProtectorLegacyGeometryMigration.convert(e);assertEquals(before,e);
        }
    }
}
