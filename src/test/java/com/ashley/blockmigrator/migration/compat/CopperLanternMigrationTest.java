package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.TestSupport;
import com.ashley.blockmigrator.migration.compile.CompiledPropertyTransform;
import com.ashley.blockmigrator.migration.compile.MigrationPackCompiler;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.nbt.StringTag;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CopperLanternMigrationTest {
    @BeforeAll static void setup(){TestSupport.ensureBootstrapped();}
    @Test void everyCopperLanternStatePreservesOrientationHangingLightAndWater() throws Exception {
        var pack=CrimeAdditionsMigrationTest.pack("supplementaries_copper_lantern_to_suppsquared");
        assertEquals(1,pack.pack().rules().size());var rule=pack.pack().rules().getFirst();
        assertEquals("supplementaries:copper_lantern",rule.from());assertEquals("suppsquared:copper_lantern",rule.to());
        // Property contract inspected directly in the installed CopperLanternBlock and its parent.
        var target=CityPreservationTest.metadata(rule.to(),BlockStateProperties.HORIZONTAL_AXIS,
                BlockStateProperties.HANGING,BlockStateProperties.LIT,BlockStateProperties.WATERLOGGED);
        var transform=CompiledPropertyTransform.compile(rule.properties(),target);
        for(String axis:List.of("x","z"))for(String hanging:List.of("false","true"))
            for(String lit:List.of("false","true"))for(String wet:List.of("false","true")) {
                var source=BlockStateTag.of(rule.from(),Map.of("axis",StringTag.valueOf(axis),
                        "hanging",StringTag.valueOf(hanging),"lit",StringTag.valueOf(lit),"waterlogged",StringTag.valueOf(wet)));
                var out=transform.apply(source,target,null);
                assertEquals(rule.to(),out.id());assertEquals(axis,out.propertyValue("axis"));
                assertEquals(hanging,out.propertyValue("hanging"));assertEquals(lit,out.propertyValue("lit"));
                assertEquals(wet,out.propertyValue("waterlogged"));assertEquals(out.toNbt(),transform.apply(out,target,null).toNbt());
            }
    }
    @Test void absentModOrMissingRuntimeTargetLeavesSourceUnmapped() throws Exception {
        var pack=CrimeAdditionsMigrationTest.pack("supplementaries_copper_lantern_to_suppsquared");
        for(Set<String> mods:List.of(Set.<String>of(),Set.of("suppsquared"))) {
            var compiled=MigrationPackCompiler.compile(List.of(pack),mods,0);
            assertFalse(compiled.anyPackUsable());
            assertNull(compiled.set().match("supplementaries:copper_lantern",BlockStateTag.ofId("supplementaries:copper_lantern")));
        }
    }
}
