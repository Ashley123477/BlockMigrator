package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.TestSupport;
import com.ashley.blockmigrator.migration.EncounterPolicy;
import com.ashley.blockmigrator.migration.compile.MigrationPackCompiler;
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

class ExpandedCompatibilityTest {
    private static final CompatibilitySnapshot SIGNS = new CompatibilitySnapshot(Set.of(), Map.of(), Map.of(),
            Set.of("farmersdelight:canvas_sign", "minecraft:hanging_sign"),
            Map.of("moa_art:maquina_discos", "moa_art:maquina_discos"));

    @BeforeAll static void bootstrap() { TestSupport.ensureBootstrapped(); }

    private static CompoundTag sign(String id) {
        CompoundTag sign = new CompoundTag();
        sign.putString("id", id);
        sign.putInt("x", 0); sign.putInt("y", 0); sign.putInt("z", 0);
        sign.putString("Text1", "{\"text\":\"Welcome\",\"bold\":true}");
        sign.putString("Text2", "{\"text\":\"Shop\"}");
        sign.putString("Color", "white");
        sign.putBoolean("GlowingText", true);
        return sign;
    }

    private static CompoundTag chunk(CompoundTag sign, BlockStateTag state) {
        CompoundTag chunk = new CompoundTag();
        ListTag entities = new ListTag(); entities.add(sign); chunk.put("block_entities", entities);
        ListTag palette = new ListTag(); palette.add(state.toNbt());
        CompoundTag bs = new CompoundTag(); bs.put("palette", palette);
        CompoundTag section = new CompoundTag(); section.putByte("Y", (byte) 0); section.put("block_states", bs);
        ListTag sections = new ListTag(); sections.add(section); chunk.put("sections", sections);
        return chunk;
    }

    private static CompoundTag entity(CompoundTag chunk) { return chunk.getList("block_entities", 10).getCompound(0); }

    @Test void canvasTextColorGlowFormattingAndFilteredTextSurviveAndReloadIsNoOp() {
        var original = sign("farmersdelight:canvas_sign");
        original.putString("FilteredText2", "{\"text\":\"Filtered shop\"}");
        var chunk = chunk(original, BlockStateTag.ofId("farmersdelight:canvas_sign"));
        var outcome = AuxiliaryBlockEntityMigration.migrate(chunk, SIGNS);
        assertEquals(1, outcome.signs());
        var front = entity(chunk).getCompound("front_text");
        assertEquals(original.getString("Text1"), front.getList("messages", 8).getString(0));
        assertEquals(original.getString("FilteredText2"), front.getList("filtered_messages", 8).getString(1));
        assertEquals("white", front.getString("color"));
        assertTrue(front.getBoolean("has_glowing_text"));
        assertEquals(4, front.getList("messages", 8).size());
        assertEquals(4, entity(chunk).getCompound("back_text").getList("messages", 8).size());
        assertFalse(AuxiliaryBlockEntityMigration.migrate(chunk, SIGNS).changed());
    }

    @Test void modernCanvasTextIsAuthoritativeAndMissingModIsUntouched() {
        var sign = sign("farmersdelight:canvas_sign");
        sign.put("front_text", new CompoundTag());
        var chunk = chunk(sign, BlockStateTag.ofId("farmersdelight:canvas_sign"));
        var before = chunk.copy();
        assertFalse(AuxiliaryBlockEntityMigration.migrate(chunk, SIGNS).changed());
        assertEquals(before, chunk);
        sign.remove("front_text");
        assertFalse(AuxiliaryBlockEntityMigration.migrate(chunk,
                new CompatibilitySnapshot(Set.of(), Map.of(), Map.of())).changed());
    }

    private static BlockStateTag legacyHanging(String wood, String axis, String attachment) {
        return BlockStateTag.of("supplementaries:hanging_sign_" + wood, Map.of(
                "axis", StringTag.valueOf(axis), "sign_attachment", StringTag.valueOf(attachment),
                "waterlogged", StringTag.valueOf("true")));
    }

    @Test void hangingSignAttachmentOrientationAndWaterAreConverted() {
        var ceiling = SupplementariesSignMigration.migrate(legacyHanging("spruce", "x", "ceiling"));
        assertEquals("minecraft:spruce_hanging_sign", ceiling.id());
        assertEquals("0", ceiling.toNbt().getCompound("Properties").getString("rotation"));
        assertEquals("true", ceiling.toNbt().getCompound("Properties").getString("waterlogged"));
        var wall = SupplementariesSignMigration.migrate(legacyHanging("dark_oak", "z", "block_block"));
        assertEquals("minecraft:dark_oak_wall_hanging_sign", wall.id());
        assertEquals("west", wall.toNbt().getCompound("Properties").getString("facing"));
        assertEquals(wall, SupplementariesSignMigration.migrate(wall));
    }

    @Test void dynamicSkyrootHangingSignUsesBirch() {
        var old = BlockStateTag.of("supplementaries:tconstruct/hanging_sign_skyroot",
                Map.of("axis", StringTag.valueOf("x"), "sign_attachment", StringTag.valueOf("ceiling")));
        assertEquals("minecraft:birch_hanging_sign", SupplementariesSignMigration.migrate(old).id());
    }

    @Test void completeChunkConvertsHangingPaletteEntityAndAllSevenStyledLines() {
        var sign = sign("supplementaries:hanging_sign_oak");
        CompoundTag holder = new CompoundTag();
        for (int i = 1; i <= 7; i++) holder.putString("Text" + i, "{\"text\":\"Line" + i + "\",\"italic\":true}");
        holder.putString("Color", "red"); holder.putBoolean("GlowingText", true);
        sign.put("TextHolder", holder);
        var chunk = chunk(sign, legacyHanging("oak", "x", "ceiling"));
        var set = MigrationPackCompiler.compile(List.of(), Set.of(), 10).set();
        var result = ChunkMigration.migrateChunk("minecraft:overworld", 0, 0, chunk, set,
                set.statistics(), set.statistics().encounters(), null, false, SIGNS);
        assertTrue(result.changed());
        assertTrue(result.errors().isEmpty());
        assertEquals("minecraft:hanging_sign", entity(chunk).getString("id"));
        var front = entity(chunk).getCompound("front_text");
        assertEquals(4, front.getList("messages", 8).size());
        for (int i = 1; i <= 7; i++) assertTrue(front.toString().contains("Line" + i));
        assertTrue(front.toString().contains("italic"));
        assertEquals(front, entity(chunk).getCompound("back_text"));
        assertTrue(front.getBoolean("has_glowing_text"));
        assertEquals("red", front.getString("color"));
        assertEquals(1, set.statistics().signsMigrated());
        assertFalse(ChunkMigration.migrateChunk("minecraft:overworld", 0, 0, chunk, set,
                set.statistics(), set.statistics().encounters(), null, false, SIGNS).changed());
    }

    @Test void signConversionDoesNotRunWhenPaletteAborts() {
        var sign = sign("farmersdelight:canvas_sign");
        var chunk = chunk(sign, BlockStateTag.ofId("missing:block"));
        var before = chunk.copy();
        var set = MigrationPackCompiler.compile(List.of(), Set.of(), 10, EncounterPolicy.ABORT_CHUNK, null).set();
        var result = ChunkMigration.migrateChunk("minecraft:overworld", 0, 0, chunk, set,
                set.statistics(), set.statistics().encounters(), null, false, SIGNS);
        assertTrue(result.aborted()); assertEquals(before, chunk);
    }

    @Test void renamedModEntityUsesActualTargetBlockAndKeepsPayload() {
        var sign = sign("moa_decor_art:maquinadediscos");
        sign.putInt("example_payload", 42);
        var chunk = chunk(sign, BlockStateTag.ofId("moa_art:maquina_discos"));
        var outcome = AuxiliaryBlockEntityMigration.migrate(chunk, SIGNS);
        assertEquals(1, outcome.renamedEntities());
        assertEquals("moa_art:maquina_discos", entity(chunk).getString("id"));
        assertEquals(42, entity(chunk).getInt("example_payload"));
    }

    @Test void stopSignsForceNormalIncludingPreviouslySavedAlt() {
        var old = BlockStateTag.of("nifty:stop_sign", Map.of("facing", StringTag.valueOf("east")));
        var fixed = NiftyPostMigration.migrate(old);
        assertEquals("false", fixed.toNbt().getCompound("Properties").getString("alt"));
        assertEquals("east", fixed.toNbt().getCompound("Properties").getString("facing"));
        var modern = BlockStateTag.of("nifty:stop_sign", Map.of("facing", StringTag.valueOf("east"), "alt", StringTag.valueOf("true")));
        assertEquals("false", NiftyPostMigration.migrate(modern).toNbt().getCompound("Properties").getString("alt"));
    }

    @Test void fantasyEntityResolvesFromMappedFurnitureAndRemainsIdempotent() {
        var old = sign("fantasyfurniture:chest");
        old.putString("CustomName", "{\"text\":\"Saved chest\"}");
        var chunk = chunk(old, BlockStateTag.ofId("fantasyfurniture_royal:chest"));
        var snapshot = new CompatibilitySnapshot(Set.of(), Map.of(), Map.of(),
                Set.of("fantasyfurniture:large_container"),
                Map.of("fantasyfurniture_royal:chest", "fantasyfurniture:large_container"));
        assertEquals(1, AuxiliaryBlockEntityMigration.migrate(chunk, snapshot).renamedEntities());
        assertEquals("fantasyfurniture:large_container", entity(chunk).getString("id"));
        assertEquals(old.getString("CustomName"), entity(chunk).getString("CustomName"));
        assertFalse(AuxiliaryBlockEntityMigration.migrate(chunk, snapshot).changed());
    }

    @Test void malformedSignTextIsReportedWithoutOverwritingOriginal() {
        var sign = sign("farmersdelight:canvas_sign"); sign.putString("Text1", "{malformed");
        var chunk = chunk(sign, BlockStateTag.ofId("farmersdelight:canvas_sign"));
        var before = chunk.copy();
        var result = AuxiliaryBlockEntityMigration.migrate(chunk, SIGNS);
        assertFalse(result.changed()); assertFalse(result.warnings().isEmpty()); assertEquals(before, chunk);
    }
}
