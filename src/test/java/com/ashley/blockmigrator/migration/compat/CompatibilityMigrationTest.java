package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.TestSupport;
import com.ashley.blockmigrator.migration.EncounterPolicy;
import com.ashley.blockmigrator.migration.compile.CompiledMigrationSet;
import com.ashley.blockmigrator.migration.compile.MigrationPackCompiler;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema;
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

class CompatibilityMigrationTest {
    private static final CompatibilitySnapshot SNAPSHOT = new CompatibilitySnapshot(
            Set.of("framedblocks:framed_tile", "framedblocks:framed_double_tile"),
            Map.of("framedblocks:framed_double_slab", "framedblocks:framed_double_tile"),
            Map.of("minecraft:water", "minecraft:water", "minecraft:lava", "minecraft:lava"));

    @BeforeAll static void bootstrap() { TestSupport.ensureBootstrapped(); }

    private static CompiledMigrationSet compile(EncounterPolicy policy) {
        var pack = MigrationPackSchema.parse("test", """
                {"format_version":1,"id":"test","version":1,"rules":[
                  {"from":"chipped:old_stone","to":"minecraft:stone","migration_class":"SAFE_AUTO"}
                ]}
                """);
        var result = MigrationPackCompiler.compile(List.of(pack.pack()), Set.of(), 10, policy,
                BlockStateTag.ofId("minecraft:barrier"));
        assertTrue(result.errors().isEmpty(), result.errors().toString());
        return result.set();
    }

    private static CompoundTag frame(String material) {
        CompoundTag entity = new CompoundTag();
        entity.putString("id", "framedblocks:framed_tile");
        entity.putInt("x", -1); entity.putInt("y", -1); entity.putInt("z", -1);
        entity.put("camo_state", BlockStateTag.ofId(material).toNbt());
        entity.putBoolean("glowing", true);
        entity.putBoolean("intangible", true);
        entity.putBoolean("reinforced", true);
        entity.putString("custom_data", "preserve");
        return entity;
    }

    private static CompoundTag chunk(CompoundTag... entities) {
        CompoundTag chunk = new CompoundTag();
        ListTag list = new ListTag();
        for (var entity : entities) list.add(entity);
        chunk.put("block_entities", list);
        return chunk;
    }

    private static CompoundTag entity(CompoundTag chunk, int index) {
        return chunk.getList("block_entities", 10).getCompound(index);
    }

    private static FramedBlocksMigration.Plan prepare(CompoundTag chunk, CompiledMigrationSet set) {
        return FramedBlocksMigration.prepare(chunk, set, SNAPSHOT, "minecraft:overworld", -1, -1);
    }

    @Test void convertsMaterialsAndRetainsOtherDataWithoutMutatingBeforeCommit() {
        var frame = frame("minecraft:oak_log");
        frame.getCompound("camo_state").put("Properties", BlockStateTag.of("minecraft:oak_log",
                Map.of("axis", StringTag.valueOf("x"))).toNbt().getCompound("Properties"));
        frame.put("camo_state_two", BlockStateTag.ofId("chipped:old_stone").toNbt());
        var chunk = chunk(frame);
        var before = chunk.copy();
        var plan = prepare(chunk, compile(EncounterPolicy.REPORT));
        assertEquals(before, chunk);
        assertEquals(2, plan.changedSlots());
        plan.commit(chunk);
        var result = entity(chunk, 0);
        assertEquals("framedblocks:block", result.getCompound("camo").getString("type"));
        assertEquals("x", result.getCompound("camo").getCompound("state").getCompound("Properties").getString("axis"));
        assertEquals("minecraft:stone", result.getCompound("camo_two").getCompound("state").getString("Name"));
        assertTrue(result.getBoolean("glowing"));
        assertTrue(result.getBoolean("intangible"));
        assertTrue(result.getBoolean("reinforced"));
        assertEquals("preserve", result.getString("custom_data"));
        assertEquals(-1, result.getInt("x"));
        assertEquals(0, result.getByte("updated"));
        assertFalse(prepare(chunk, compile(EncounterPolicy.REPORT)).changed());
    }

    @Test void modernCamoIncludingDeliberatelyEmptyCompoundAlwaysWins() {
        var frame = frame("minecraft:stone");
        frame.put("camo", new CompoundTag());
        var chunk = chunk(frame);
        var before = chunk.copy();
        var plan = prepare(chunk, compile(EncounterPolicy.REPORT));
        plan.commit(chunk);
        assertFalse(plan.changed());
        assertEquals(before, chunk);
    }

    @Test void airAndLiquidsUseTheirOwnContainerTypes() {
        var chunk = chunk(frame("minecraft:air"), frame("minecraft:water"), frame("minecraft:lava"));
        var plan = prepare(chunk, compile(EncounterPolicy.REPORT));
        plan.commit(chunk);
        assertEquals("framedblocks:empty", entity(chunk, 0).getCompound("camo").getString("type"));
        assertEquals("framedblocks:fluid", entity(chunk, 1).getCompound("camo").getString("type"));
        assertEquals("minecraft:water", entity(chunk, 1).getCompound("camo").getString("fluid"));
        assertEquals("down", entity(chunk, 2).getCompound("camo").getString("flow_dir"));
    }

    @Test void unknownMaterialsAreReportedAndOriginalTagsStayIntact() {
        var chunk = chunk(frame("missing:material"));
        var before = chunk.copy();
        var set = compile(EncounterPolicy.REPORT);
        var plan = prepare(chunk, set);
        plan.commit(chunk);
        assertFalse(plan.changed());
        assertFalse(plan.warnings().isEmpty());
        assertEquals(before, chunk);
        assertNotNull(set.statistics().encounters().record("missing:material"));
    }

    @Test void fallbackPolicyAppliesInsideFrames() {
        var chunk = chunk(frame("missing:material"));
        prepare(chunk, compile(EncounterPolicy.REPLACE_WITH_FALLBACK)).commit(chunk);
        assertEquals("minecraft:barrier", entity(chunk, 0).getCompound("camo").getCompound("state").getString("Name"));
    }

    @Test void frameAbortLeavesOtherFramesAndPalettesUntouched() {
        var chunk = chunk(frame("minecraft:stone"), frame("missing:material"));
        section(chunk, "chipped:old_stone");
        var before = chunk.copy();
        var set = compile(EncounterPolicy.ABORT_CHUNK);
        var result = ChunkMigration.migrateChunk("minecraft:overworld", -1, -1, chunk, set,
                set.statistics(), set.statistics().encounters(), null, false, SNAPSHOT);
        assertTrue(result.aborted());
        assertEquals(before, chunk);
    }

    @Test void paletteAbortDiscardsPreparedFrameChanges() {
        var chunk = chunk(frame("minecraft:stone"));
        section(chunk, "missing:block");
        var before = chunk.copy();
        var set = compile(EncounterPolicy.ABORT_CHUNK);
        var result = ChunkMigration.migrateChunk("minecraft:overworld", -1, -1, chunk, set,
                set.statistics(), set.statistics().encounters(), null, false, SNAPSHOT);
        assertTrue(result.aborted());
        assertEquals(before, chunk);
        assertEquals(0, set.statistics().framedMaterialsMigrated());
    }

    private static void section(CompoundTag chunk, String block) {
        CompoundTag section = new CompoundTag();
        section.putByte("Y", (byte) -1);
        CompoundTag bs = new CompoundTag();
        ListTag palette = new ListTag();
        palette.add(BlockStateTag.ofId(block).toNbt());
        bs.put("palette", palette);
        section.put("block_states", bs);
        ListTag sections = new ListTag();
        sections.add(section);
        chunk.put("sections", sections);
    }

    @Test void resolvesConsolidatedEntityIdFromPackedPaletteAtNegativeCoordinates() {
        var frame = frame("minecraft:stone");
        frame.putString("id", "framedblocks:framed_double_slab");
        var chunk = chunk(frame);
        section(chunk, "minecraft:air");
        var bs = chunk.getList("sections", 10).getCompound(0).getCompound("block_states");
        bs.getList("palette", 10).add(BlockStateTag.ofId("framedblocks:framed_double_slab").toNbt());
        int[] indices = new int[4096];
        indices[4095] = 1;
        bs.putLongArray("data", PaletteRepacker.pack(indices, 4));
        var plan = prepare(chunk, compile(EncounterPolicy.REPORT));
        plan.commit(chunk);
        assertTrue(plan.warnings().isEmpty());
        assertEquals("framedblocks:framed_double_tile", entity(chunk, 0).getString("id"));
    }

    @Test void noFramedModLeavesDataAlone() {
        var chunk = chunk(frame("minecraft:stone"));
        var plan = FramedBlocksMigration.prepare(chunk, compile(EncounterPolicy.REPORT),
                new CompatibilitySnapshot(Set.of(), Map.of(), Map.of()), "minecraft:overworld", 0, 0);
        assertFalse(plan.changed());
    }

    @Test void malformedFrameDoesNotPreventAnotherFrameMigrating() {
        var bad = frame("minecraft:stone");
        bad.putString("camo_state", "broken");
        var chunk = chunk(bad, frame("minecraft:stone"));
        var plan = prepare(chunk, compile(EncounterPolicy.REPORT));
        plan.commit(chunk);
        assertEquals(1, plan.changedSlots());
        assertEquals(bad, entity(chunk, 0));
        assertTrue(entity(chunk, 1).contains("camo"));
    }

    @Test void frameOnlyChangesCountAsChangedChunksAndAreIdempotent() {
        var chunk = chunk(frame("minecraft:stone"));
        var set = compile(EncounterPolicy.REPORT);
        var outcome = ChunkMigration.migrateChunk("minecraft:overworld", -1, -1, chunk, set,
                set.statistics(), set.statistics().encounters(), null, false, SNAPSHOT);
        assertTrue(outcome.changed());
        assertEquals(1, set.statistics().chunksChanged());
        assertEquals(1, set.statistics().framedMaterialsMigrated());
        outcome = ChunkMigration.migrateChunk("minecraft:overworld", -1, -1, chunk, set,
                set.statistics(), set.statistics().encounters(), null, false, SNAPSHOT);
        assertFalse(outcome.changed());
        assertEquals(1, set.statistics().framedMaterialsMigrated());
    }

    @Test void legacyPostsAreUprightDryAndHaveNoPhantomChainsForEveryOldFacing() {
        for (String id : List.of("nifty:sign_post_wood", "nifty:sign_post_metal")) {
            for (String facing : List.of("north", "south", "east", "west")) {
                var original = BlockStateTag.of(id, Map.of("facing", StringTag.valueOf(facing)));
                var migrated = NiftyPostMigration.migrate(original);
                var props = migrated.toNbt().getCompound("Properties");
                assertEquals("y", props.getString("axis"));
                assertEquals("false", props.getString("waterlogged"));
                assertFalse(props.contains("facing"));
                assertEquals("false", props.getString("chain_up"));
                assertEquals(migrated, NiftyPostMigration.migrate(migrated));
                assertEquals(facing, original.toNbt().getCompound("Properties").getString("facing"));
            }
        }
    }

    @Test void modernPostsAndUnrelatedBlocksAreNotChanged() {
        var modern = BlockStateTag.of("nifty:sign_post_metal", Map.of(
                "axis", StringTag.valueOf("x"), "waterlogged", StringTag.valueOf("true")));
        assertEquals(modern, NiftyPostMigration.migrate(modern));
        var unrelated = BlockStateTag.of("nifty:another_block", Map.of("facing", StringTag.valueOf("north")));
        assertEquals(unrelated, NiftyPostMigration.migrate(unrelated));
    }
}
