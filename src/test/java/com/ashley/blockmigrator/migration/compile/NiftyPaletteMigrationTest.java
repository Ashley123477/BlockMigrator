package com.ashley.blockmigrator.migration.compile;

import com.ashley.blockmigrator.TestSupport;
import com.ashley.blockmigrator.migration.EncounterPolicy;
import com.ashley.blockmigrator.migration.EncounterReporter;
import com.ashley.blockmigrator.migration.MigrationStatistics;
import com.ashley.blockmigrator.migration.palette.PaletteMigrator;
import com.ashley.blockmigrator.migration.palette.PaletteRepacker;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NiftyPaletteMigrationTest {
    @BeforeAll static void bootstrap() { TestSupport.ensureBootstrapped(); }

    private static CompiledMigrationSet set(boolean installed) {
        var stats = new MigrationStatistics();
        stats.bindEncounters(new EncounterReporter(10));
        return new CompiledMigrationSet(Map.of(), Map.of(), Set.of(),
                installed ? Set.of("nifty:sign_post_metal", "minecraft:stone") : Set.of("minecraft:stone"),
                List.of(), stats, null, null, true, EncounterPolicy.REPORT, null, 0);
    }

    private static CompoundTag chunk() {
        ListTag palette = new ListTag();
        for (String facing : List.of("north", "south", "east", "west")) {
            palette.add(BlockStateTag.of("nifty:sign_post_metal", Map.of("facing", StringTag.valueOf(facing))).toNbt());
        }
        palette.add(BlockStateTag.ofId("minecraft:stone").toNbt());
        int[] indices = new int[4096];
        for (int i = 0; i < indices.length; i++) indices[i] = i % 5;
        CompoundTag bs = new CompoundTag();
        bs.put("palette", palette);
        bs.putLongArray("data", PaletteRepacker.pack(indices, 4));
        CompoundTag section = new CompoundTag();
        section.put("block_states", bs);
        ListTag sections = new ListTag();
        sections.add(section);
        CompoundTag chunk = new CompoundTag();
        chunk.put("sections", sections);
        return chunk;
    }

    private static PaletteMigrator.ChunkOutcome migrate(CompoundTag chunk, CompiledMigrationSet set) {
        return PaletteMigrator.migrateChunk("minecraft:overworld", 0, 0, chunk, set,
                set.statistics(), set.statistics().encounters(), null, false);
    }

    @Test void mergingOldFacingVariantsRepacksAllPositionsAndReloadDoesNothing() {
        var chunk = chunk();
        var set = set(true);
        var result = migrate(chunk, set);
        assertTrue(result.changed());
        assertEquals(1, result.repackedSections());
        assertEquals(3277, result.positionsTransformed());
        var bs = chunk.getList("sections", 10).getCompound(0).getCompound("block_states");
        assertEquals(2, bs.getList("palette", 10).size());
        int[] indices = PaletteRepacker.unpack(bs.getLongArray("data"), 4);
        for (int i = 0; i < indices.length; i++) assertEquals(i % 5 == 4 ? 1 : 0, indices[i]);
        var saved = chunk.copy();
        assertFalse(migrate(chunk, set).changed());
        assertEquals(saved, chunk);
    }

    @Test void absentNiftyModDoesNotRewriteItsStates() {
        var chunk = chunk();
        var before = chunk.copy();
        assertFalse(migrate(chunk, set(false)).changed());
        assertEquals(before, chunk);
    }
}
