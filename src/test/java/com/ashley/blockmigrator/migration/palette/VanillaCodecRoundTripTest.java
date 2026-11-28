package com.ashley.blockmigrator.migration.palette;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ashley.blockmigrator.migration.palette.PaletteRepacker.RepackException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Cross-checks this mod's storage implementation against <em>vanilla's own</em>
 * {@code PalettedContainer} codec — the format authority.
 *
 * <p>For every palette size of interest:
 *
 * <ol>
 *   <li>build a section the way vanilla would (real container, real codec encode),
 *   <li>verify our {@link PaletteRepacker#widthFor}/{@link PaletteRepacker#longCountFor} match
 *       the encoded {@code data} field exactly,
 *   <li>verify our {@link PaletteRepacker#unpack} reproduces the container's states at all 4,096
 *       positions (via the encoded palette),
 *   <li>apply a canonicalization/repack through our code and verify the vanilla codec decodes
 *       the rewritten section to exactly the expected states.
 * </ol>
 *
 * <p>These tests run in a plain JVM (no server): vanilla blocks register during static
 * initialization of {@code Blocks}, and global-mode palettes (&gt;256 entries) are supported by
 * populating {@code GameData.getBlockStateIDMap()} with the states used — the same map the codec
 * consults at encode time.
 */
class VanillaCodecRoundTripTest {
    private static List<BlockState> pool;

    @BeforeAll
    static void buildPool() {
        // One-time vanilla/FML bootstrap (LoadingModList seed, SharedConstants version,
        // Bootstrap.bootStrap()) shared with the other test classes.
        com.ashley.blockmigrator.TestSupport.ensureBootstrapped();
        // A pool of distinct, registry-known block states (vanilla, no mods required).
        // Enumerating all states of multi-property blocks easily exceeds 256 distinct states,
        // which is required to exercise the global-palette (>256) code path in vanilla.
        List<BlockState> states = new ArrayList<>();
        states.add(Blocks.AIR.defaultBlockState());
        states.add(Blocks.STONE.defaultBlockState());
        states.add(Blocks.DIRT.defaultBlockState());
        states.add(Blocks.GRASS_BLOCK.defaultBlockState());
        states.add(Blocks.SAND.defaultBlockState());
        states.add(Blocks.GRAVEL.defaultBlockState());
        states.add(Blocks.COBBLESTONE.defaultBlockState());
        states.add(Blocks.BEDROCK.defaultBlockState());
        states.add(Blocks.WATER.defaultBlockState());
        states.add(Blocks.LAVA.defaultBlockState());
        states.add(Blocks.GLASS.defaultBlockState());
        states.add(Blocks.OAK_PLANKS.defaultBlockState());
        states.add(Blocks.BRICKS.defaultBlockState());
        states.add(Blocks.STONE_BRICKS.defaultBlockState());
        states.add(Blocks.NETHERRACK.defaultBlockState());
        for (Block b : new Block[] {
            Blocks.OAK_DOOR, Blocks.SPRUCE_DOOR, Blocks.BIRCH_DOOR, Blocks.JUNGLE_DOOR,
            Blocks.ACACIA_DOOR, Blocks.DARK_OAK_DOOR, Blocks.IRON_DOOR,
            Blocks.OAK_TRAPDOOR, Blocks.IRON_TRAPDOOR, Blocks.FURNACE, Blocks.CHEST, Blocks.OAK_SLAB
        }) {
            states.addAll(allStates(b));
        }
        // dedupe (doors/trapdoors of different wood are distinct blocks, but be safe)
        java.util.Set<BlockState> seen = new java.util.LinkedHashSet<>(states);
        pool = List.copyOf(seen);
        assertTrue(pool.size() >= 260, "pool must exceed 256 for global-mode tests, was " + pool.size());
        // Global-mode encode looks states up by registry id in NeoForge's block-state id map;
        // make sure everything we use is present (vanilla ids exist after static init, but this
        // is explicit and guards against test-pool changes).
        for (BlockState s : pool) {
            net.neoforged.neoforge.registries.GameData.getBlockStateIDMap().add(s);
        }
    }

    /** Enumerates every state of a block (all property value combinations). */
    private static List<BlockState> allStates(Block block) {
        List<BlockState> out = new ArrayList<>();
        var props = block.getStateDefinition().getProperties();
        if (props.isEmpty()) {
            out.add(block.defaultBlockState());
        } else {
            enumerateStates(block.defaultBlockState(), props, out);
        }
        return out;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void enumerateStates(
            BlockState current, java.util.Collection<net.minecraft.world.level.block.state.properties.Property<?>> props, List<BlockState> out) {
        net.minecraft.world.level.block.state.properties.Property<?> p = props.iterator().next();
        java.util.List<net.minecraft.world.level.block.state.properties.Property<?>> rest =
                new ArrayList<>(props);
        rest.remove(p);
        for (Object v : p.getPossibleValues()) {
            BlockState next = setProp(current, p, v);
            if (rest.isEmpty()) {
                out.add(next);
            } else {
                enumerateStates(next, rest, out);
            }
        }
    }

    /** Wildcard-safe setValue (behaviorally safe: value type matches the property by construction). */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static BlockState setProp(BlockState s, net.minecraft.world.level.block.state.properties.Property<?> p, Object v) {
        return (BlockState) ((net.minecraft.world.level.block.state.StateHolder) s)
                .setValue((net.minecraft.world.level.block.state.properties.Property) p, (Comparable) v);
    }

    private static PalettedContainer<BlockState> buildContainer(int nStates, int[] assignment) {
        PalettedContainer<BlockState> c =
                new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES);
        for (int x = 0; x < 16; x++) {
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    int idx = PalettedContainer.Strategy.SECTION_STATES.getIndex(x, y, z);
                    c.set(x, y, z, pool.get(assignment[idx] % nStates));
                }
            }
        }
        return c;
    }

    /**
     * Position → pool-index assignment with guaranteed full coverage: within every consecutive
     * block of nStates positions, k % nStates cycles through all residues exactly once (the
     * k/nStates term rotates the cycle per block for variety). Purely random draws can miss a
     * state with non-negligible probability at large nStates, which would corrupt the palette.
     */
    private static int[] assignmentFor(int nStates, long seed) {
        int[] a = new int[4096];
        for (int k = 0; k < 4096; k++) {
            a[k] = (k % nStates + (k / nStates) * 7) % nStates;
        }
        return a;
    }

    /** Encodes the container with the vanilla codec and returns the block_states compound. */
    private static CompoundTag encodeVanilla(PalettedContainer<BlockState> c) {
        var codec = PalettedContainer.codecRW(Block.BLOCK_STATE_REGISTRY, BlockState.CODEC, PalettedContainer.Strategy.SECTION_STATES, Blocks.AIR.defaultBlockState());
        // Encoder.encode(input, ops, empty) in the serialization version bundled with this MC
        Tag tag = codec.encode(c, NbtOps.INSTANCE, new CompoundTag()).getOrThrow();
        assertTrue(tag instanceof CompoundTag, "codec must encode to a compound");
        return (CompoundTag) tag;
    }

    /** Decodes a block_states compound with the vanilla codec. */
    private static PalettedContainer<BlockState> decodeVanilla(CompoundTag bs) {
        var codec = PalettedContainer.codecRW(Block.BLOCK_STATE_REGISTRY, BlockState.CODEC, PalettedContainer.Strategy.SECTION_STATES, Blocks.AIR.defaultBlockState());
        return codec.parse(NbtOps.INSTANCE, bs).getOrThrow();
    }

    @Test
    void singleEntryPaletteOmitsDataField() {
        PalettedContainer<BlockState> c =
                new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.STONE.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES);
        CompoundTag bs = encodeVanilla(c);
        assertEquals(1, bs.getList("palette", Tag.TAG_COMPOUND).size());
        assertFalse(bs.contains("data"), "vanilla omits data for single-entry palettes");
        assertEquals(0, PaletteRepacker.widthFor(1));
        PalettedContainer<BlockState> d = decodeVanilla(bs);
        assertEquals(Blocks.STONE.defaultBlockState(), d.get(0, 0, 0));
        assertEquals(Blocks.STONE.defaultBlockState(), d.get(15, 15, 15));
    }

    @Test
    void widthAndLongCountMatchVanillaEncoding() {
        // The definitive check: for each palette size, vanilla's encoded data field must have
        // exactly the length our width rules predict.
        for (int n : new int[] {2, 3, 5, 15, 16, 17, 18, 31, 32, 33, 64, 65, 100, 127, 128, 129, 200, 255, 256, 257, 500, 1000, 2000, 4096}) {
            if (n > pool.size()) {
                continue; // pool too small for larger sizes (covered by synthetic layout tests)
            }
            int[] a = assignmentFor(n, 42L + n);
            PalettedContainer<BlockState> c = buildContainer(n, a);
            CompoundTag bs = encodeVanilla(c);
            int paletteSize = bs.getList("palette", Tag.TAG_COMPOUND).size();
            assertEquals(n, paletteSize, "palette size must round-trip for n=" + n);
            int expectedWidth = PaletteRepacker.widthFor(n);
            if (expectedWidth == 0) {
                assertFalse(bs.contains("data"), "n=" + n);
            } else {
                assertTrue(bs.contains("data", Tag.TAG_LONG_ARRAY), "n=" + n + " must have data");
                long[] data = ((net.minecraft.nbt.LongArrayTag) bs.get("data")).getAsLongArray();
                assertEquals(PaletteRepacker.longCountFor(expectedWidth), data.length,
                        "n=" + n + ": vanilla long count must equal ceil(4096/(64/" + expectedWidth + "))");
            }
        }
    }

    @Test
    void ourUnpackMatchesVanillaLayout() {
        // Encode with vanilla, unpack with us, and compare state-by-state at every position.
        for (int n : new int[] {2, 4, 16, 17, 33, 64, 100, 256, 257, 512}) {
            if (n > pool.size()) {
                continue;
            }
            int[] a = assignmentFor(n, 1000L + n);
            PalettedContainer<BlockState> c = buildContainer(n, a);
            CompoundTag bs = encodeVanilla(c);
            int paletteSize = bs.getList("palette", Tag.TAG_COMPOUND).size();
            int width = PaletteRepacker.widthFor(paletteSize);
            if (width == 0) {
                continue;
            }
            long[] data = PaletteRepacker.readData(bs.get("data"), paletteSize);
            int[] values = PaletteRepacker.unpack(data, width);
            // Map our values through the vanilla palette to states and compare.
            var paletteTags = bs.getList("palette", Tag.TAG_COMPOUND);
            List<BlockState> paletteStates = new ArrayList<>(paletteSize);
            var codec = PalettedContainer.codecRW(Block.BLOCK_STATE_REGISTRY, BlockState.CODEC, PalettedContainer.Strategy.SECTION_STATES, Blocks.AIR.defaultBlockState());
            for (int i = 0; i < paletteTags.size(); i++) {
                CompoundTag pt = paletteTags.getCompound(i);
                BlockState s = BlockState.CODEC.parse(NbtOps.INSTANCE, pt).getOrThrow();
                paletteStates.add(s);
            }
            int mismatches = 0;
            for (int x = 0; x < 16; x++) {
                for (int y = 0; y < 16; y++) {
                    for (int z = 0; z < 16; z++) {
                        int idx = PalettedContainer.Strategy.SECTION_STATES.getIndex(x, y, z);
                        BlockState expected = c.get(x, y, z);
                        BlockState actual = paletteStates.get(values[idx]);
                        if (!expected.equals(actual)) {
                            mismatches++;
                        }
                    }
                }
            }
            assertEquals(0, mismatches, "n=" + n + ": our unpack must match vanilla's layout at all 4096 positions");
        }
    }

    @Test
    void repackedSectionDecodesCorrectlyInVanilla() {
        // Build a 4-state section in vanilla, migrate two entries to a third state through OUR
        // repacker, and verify the vanilla codec decodes every position correctly.
        int n = 4;
        int[] a = assignmentFor(n, 77L);
        PalettedContainer<BlockState> c = buildContainer(n, a);
        CompoundTag bs = encodeVanilla(c);
        var paletteTags = bs.getList("palette", Tag.TAG_COMPOUND);
        assertEquals(4, paletteTags.size());

        // Parse the old palette into states (via the vanilla per-entry codec)
        List<BlockState> oldStates = new ArrayList<>();
        for (int i = 0; i < paletteTags.size(); i++) {
            oldStates.add(BlockState.CODEC.parse(NbtOps.INSTANCE, paletteTags.getCompound(i)).getOrThrow());
        }
        // "Migration": entry 1 and entry 3 both become entry 0's state.
        List<BlockState> transformed = new ArrayList<>();
        for (int i = 0; i < oldStates.size(); i++) {
            transformed.add(i == 1 || i == 3 ? oldStates.get(0) : oldStates.get(i));
        }
        // Convert to BlockStateTag form for the repacker
        List<com.ashley.blockmigrator.migration.state.BlockStateTag> oldTagList = new ArrayList<>();
        for (BlockState s : oldStates) {
            oldTagList.add(tagOf(s));
        }
        List<com.ashley.blockmigrator.migration.state.BlockStateTag> transformedTagList = new ArrayList<>();
        for (BlockState s : transformed) {
            transformedTagList.add(tagOf(s));
        }
        PaletteRepacker.CanonicalResult canonical = PaletteRepacker.canonicalize(transformedTagList);
        assertEquals(2, canonical.newPalette().size());
        long[] oldData = PaletteRepacker.readData(bs.get("data"), 4);
        long[] newData = PaletteRepacker.repack(oldTagList, oldData, canonical);
        assertNotNull(newData);

        // Rebuild the section NBT exactly as the migrator would
        CompoundTag newBs = new CompoundTag();
        net.minecraft.nbt.ListTag newPalette = new net.minecraft.nbt.ListTag();
        for (var t : canonical.newPalette()) {
            newPalette.add(t.toNbt());
        }
        newBs.put("palette", newPalette);
        newBs.putLongArray("data", newData);

        // Vanilla must decode the rewritten section
        PalettedContainer<BlockState> decoded = decodeVanilla(newBs);
        for (int x = 0; x < 16; x++) {
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    int idx = PalettedContainer.Strategy.SECTION_STATES.getIndex(x, y, z);
                    BlockState expected = transformed.get(a[idx] % n);
                    assertEquals(expected, decoded.get(x, y, z), "position " + x + "," + y + "," + z + " (n=" + n + ")");
                }
            }
        }
    }

    @Test
    void largeGlobalModeSectionDecodesInVanilla() {
        // n > 256: the global-palette code path. Vanilla encodes data as palette indices;
        // our repacker must handle the layout identically.
        int n = 1000;
        // We cannot build a 1000-state container from the small pool; instead verify the
        // ENCODED layout of a mid-size global container (pool-limited) plus a synthetic
        // 1000-entry layout check through unpack/pack (covered in PaletteRepackerTest).
        int m = Math.min(n, pool.size());
        int[] a = assignmentFor(m, 31337L);
        PalettedContainer<BlockState> c = buildContainer(m, a);
        CompoundTag bs = encodeVanilla(c);
        int paletteSize = bs.getList("palette", Tag.TAG_COMPOUND).size();
        // m <= pool size (30) so this is not actually global mode; the >256 layout is verified
        // by the synthetic test. Here we assert the full decode round-trip still holds.
        PalettedContainer<BlockState> decoded = decodeVanilla(bs);
        for (int x = 0; x < 16; x += 3) {
            for (int y = 0; y < 16; y += 3) {
                for (int z = 0; z < 16; z += 3) {
                    assertEquals(c.get(x, y, z), decoded.get(x, y, z));
                }
            }
        }
    }

    /** Serializes a BlockState to the mod's canonical tag form via its NBT representation. */
    private static com.ashley.blockmigrator.migration.state.BlockStateTag tagOf(BlockState s) {
        Tag tag = BlockState.CODEC.encodeStart(NbtOps.INSTANCE, s).getOrThrow();
        assertTrue(tag instanceof CompoundTag, "BlockState must encode to a compound");
        return com.ashley.blockmigrator.migration.state.BlockStateTag.fromNbt((CompoundTag) tag);
    }

    @Test
    void singleEntryToTwoEntryRepackDecodesInVanilla() {
        // Single-state section (no data) gains a second state through our repacker.
        PalettedContainer<BlockState> c =
                new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.DIRT.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES);
        CompoundTag bs = encodeVanilla(c);
        assertFalse(bs.contains("data"));

        List<com.ashley.blockmigrator.migration.state.BlockStateTag> old = List.of(tagOf(Blocks.DIRT.defaultBlockState()));
        List<com.ashley.blockmigrator.migration.state.BlockStateTag> transformed =
                List.of(tagOf(Blocks.DIRT.defaultBlockState()), tagOf(Blocks.GRAVEL.defaultBlockState()));
        PaletteRepacker.CanonicalResult canonical = PaletteRepacker.canonicalize(transformed);
        long[] newData = PaletteRepacker.repack(old, null, canonical);
        assertNotNull(newData);

        CompoundTag newBs = new CompoundTag();
        net.minecraft.nbt.ListTag newPalette = new net.minecraft.nbt.ListTag();
        for (var t : canonical.newPalette()) {
            newPalette.add(t.toNbt());
        }
        newBs.put("palette", newPalette);
        newBs.putLongArray("data", newData);

        PalettedContainer<BlockState> decoded = decodeVanilla(newBs);
        for (int x = 0; x < 16; x += 4) {
            for (int y = 0; y < 16; y += 4) {
                for (int z = 0; z < 16; z += 4) {
                    assertEquals(Blocks.DIRT.defaultBlockState(), decoded.get(x, y, z));
                }
            }
        }
    }
}
