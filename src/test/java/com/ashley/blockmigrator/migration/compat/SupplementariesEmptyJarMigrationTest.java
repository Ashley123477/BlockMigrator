package com.ashley.blockmigrator.migration.compat;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class SupplementariesEmptyJarMigrationTest {
    @Test void observedEmptyFluidBecomesNativeCodecAndKeepsExactArchive() {
        var chunk=new CompoundTag();var entity=new CompoundTag();entity.putString("id","supplementaries:jar");
        var fluid=new CompoundTag();fluid.putString("Fluid","minecraft:empty");fluid.putInt("Count",0);fluid.putInt("CachedColor",0);entity.put("FluidHolder",fluid);
        var roots=new ListTag();roots.add(entity);chunk.put("block_entities",roots);
        assertEquals(1,SupplementariesEmptyJarMigration.convert(chunk));
        assertEquals(fluid,entity.getCompound("blockmigrator:legacyEmptyJarFluid"));
        assertEquals("moonlight:empty",entity.getCompound("FluidHolder").getString("id"));
        var once=chunk.copy();assertEquals(0,SupplementariesEmptyJarMigration.convert(chunk));assertEquals(once,chunk);
    }
    @Test void filledOrMalformedFluidIsNeverAssumedEmpty() {
        for(int amount:new int[]{-1,1,1000}) {
            var chunk=new CompoundTag();var entity=new CompoundTag();entity.putString("id","supplementaries:jar");
            var fluid=new CompoundTag();fluid.putString("Fluid","minecraft:empty");fluid.putInt("Count",amount);entity.put("FluidHolder",fluid);
            var roots=new ListTag();roots.add(entity);chunk.put("block_entities",roots);var before=chunk.copy();
            assertEquals(0,SupplementariesEmptyJarMigration.convert(chunk));assertEquals(before,chunk);
        }
    }
}
