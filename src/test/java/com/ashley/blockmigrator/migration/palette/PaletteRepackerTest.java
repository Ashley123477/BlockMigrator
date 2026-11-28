package com.ashley.blockmigrator.migration.palette;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ashley.blockmigrator.migration.palette.PaletteRepacker.RepackException;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Pure tests of the 1.21.1 section bit storage layout. The vanilla cross-check (decode output
 * through the real {@code PalettedContainer} codec) lives in
 * {@link VanillaCodecRoundTripTest}.
 */
class PaletteRepackerTest {

    // ------------------------------------------------------------------
    // width rules
    // ------------------------------------------------------------------

    @Test
    void widthForSingleEntryIsZero() {
        assertEquals(0, PaletteRepacker.widthFor(1));
    }

    @Test
    void widthForLinearRangeIsAlwaysFour() {
        for (int n = 2; n <= 16; n++) {
            assertEquals(4, PaletteRepacker.widthFor(n), "n=" + n);
        }
    }

    @Test
    void widthForHashRangeIsCeilLog2() {
        assertEquals(5, PaletteRepacker.widthFor(17));
        assertEquals(5, PaletteRepacker.widthFor(32));
        assertEquals(6, PaletteRepacker.widthFor(33));
        assertEquals(6, PaletteRepacker.widthFor(64));
        assertEquals(7, PaletteRepacker.widthFor(65));
        assertEquals(8, PaletteRepacker.widthFor(129));
        assertEquals(8, PaletteRepacker.widthFor(256));
        assertEquals(9, PaletteRepacker.widthFor(257));
        assertEquals(9, PaletteRepacker.widthFor(512));
        assertEquals(12, PaletteRepacker.widthFor(4096));
    }

    @Test
    void widthForRejectsBadSizes() {
        assertThrows(RepackException.class, () -> PaletteRepacker.widthFor(0));
        assertThrows(RepackException.class, () -> PaletteRepacker.widthFor(4097));
    }

    @Test
    void ceilLog2Values() {
        assertEquals(0, PaletteRepacker.ceilLog2(1));
        assertEquals(1, PaletteRepacker.ceilLog2(2));
        assertEquals(2, PaletteRepacker.ceilLog2(3));
        assertEquals(4, PaletteRepacker.ceilLog2(16));
        assertEquals(5, PaletteRepacker.ceilLog2(17));
        assertEquals(12, PaletteRepacker.ceilLog2(4096));
    }

    @Test
    void longCountForMatchesVanillaLayout() {
        // ceil(4096 / (64 / bits))
        assertEquals(256, PaletteRepacker.longCountFor(4));
        assertEquals(342, PaletteRepacker.longCountFor(5));
        assertEquals(410, PaletteRepacker.longCountFor(6));
        assertEquals(456, PaletteRepacker.longCountFor(7));
        assertEquals(512, PaletteRepacker.longCountFor(8));
        assertEquals(586, PaletteRepacker.longCountFor(9));
        assertEquals(683, PaletteRepacker.longCountFor(10));
        assertEquals(820, PaletteRepacker.longCountFor(11));
        assertEquals(820, PaletteRepacker.longCountFor(12));
    }

    @Test
    void valuesPerLongIsIntegerDivision() {
        assertEquals(16, PaletteRepacker.valuesPerLong(4));
        assertEquals(12, PaletteRepacker.valuesPerLong(5));
        assertEquals(10, PaletteRepacker.valuesPerLong(6));
        assertEquals(9, PaletteRepacker.valuesPerLong(7));
        assertEquals(8, PaletteRepacker.valuesPerLong(8));
        assertEquals(7, PaletteRepacker.valuesPerLong(9));
    }

    // ------------------------------------------------------------------
    // unpack/pack round-trips
    // ------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(ints = {4, 5, 6, 7, 8, 9, 10, 11, 12})
    void roundTripAtBoundaryWidths(int bits) {
        int vpl = PaletteRepacker.valuesPerLong(bits);
        // worst case: each group of vpl values uses the full bit range
        int[] values = new int[4096];
        int max = (1 << bits) - 1;
        for (int k = 0; k < 4096; k++) {
            values[k] = (int) (((long) k * 2654435761L) % (max + 1)); // deterministic pseudo-random spread
        }
        long[] packed = PaletteRepacker.pack(values, bits);
        assertEquals(PaletteRepacker.longCountFor(bits), packed.length);
        int[] unpacked = PaletteRepacker.unpack(packed, bits);
        assertArrayEquals(values, unpacked, "bits=" + bits);
        // the last long must be partially filled, never spanning
        assertNotNull(unpacked);
        assertEquals(4096, unpacked.length);
        // every group boundary: value k lives in long k/vpl
        int probe = 4095;
        int expected = (int) ((packed[probe / vpl] >>> ((probe % vpl) * bits)) & ((1L << bits) - 1));
        assertEquals(values[probe], expected);
    }

    @Test
    void roundTripRandomManySeeds() {
        Random rnd = new Random(12345);
        for (int bits = 4; bits <= 12; bits++) {
            for (int trial = 0; trial < 25; trial++) {
                int max = (1 << bits) - 1;
                int[] values = new int[4096];
                for (int k = 0; k < 4096; k++) {
                    values[k] = rnd.nextInt(max + 1);
                }
                long[] packed = PaletteRepacker.pack(values, bits);
                int[] unpacked = PaletteRepacker.unpack(packed, bits);
                assertArrayEquals(values, unpacked, "bits=" + bits + " trial=" + trial);
            }
        }
    }

    @Test
    void allZeroAndAllMax() {
        for (int bits : new int[] {4, 5, 12}) {
            int max = (1 << bits) - 1;
            int[] zeros = new int[4096];
            long[] packedZeros = PaletteRepacker.pack(zeros, bits);
            assertTrue(Arrays.stream(packedZeros).allMatch(l -> l == 0L));
            assertArrayEquals(zeros, PaletteRepacker.unpack(packedZeros, bits));

            int[] fulls = new int[4096];
            Arrays.fill(fulls, max);
            long[] packedFulls = PaletteRepacker.pack(fulls, bits);
            assertArrayEquals(fulls, PaletteRepacker.unpack(packedFulls, bits));
        }
    }

    @Test
    void valuesNeverSpanLongs() {
        // bits=5: 12 values per long. Value 11 (last of long 0) and value 12 (first of long 1)
        // must be fully inside their respective longs.
        int bits = 5;
        int[] values = new int[4096];
        values[11] = 31; // all bits set within value 11
        values[12] = 30;
        long[] packed = PaletteRepacker.pack(values, bits);
        assertEquals(0xFFFFFFFFF_FL & ((packed[0] >>> 55)), 31L);
        assertEquals(0x1FL & packed[1], 30L);
        // long 0's top 4 bits (beyond value 11's 5 bits) must be zero
        assertEquals(0L, packed[0] & (0xF0L << 60));
    }

    // ------------------------------------------------------------------
    // malformed input
    // ------------------------------------------------------------------

    @Test
    void unpackRejectsWrongLength() {
        long[] data = new long[PaletteRepacker.longCountFor(4)];
        data[10] = 1L;
        assertThrows(RepackException.class, () -> PaletteRepacker.unpack(Arrays.copyOf(data, data.length - 1), 4));
        assertThrows(RepackException.class, () -> PaletteRepacker.unpack(Arrays.copyOf(data, data.length + 1), 4));
        assertThrows(RepackException.class, () -> PaletteRepacker.unpack(null, 4));
    }

    @Test
    void packRejectsOutOfRangeValues() {
        int[] values = new int[4096];
        values[0] = 1 << 4; // needs 5 bits
        assertThrows(RepackException.class, () -> PaletteRepacker.pack(values, 4));
        int[] negative = new int[4096];
        negative[3] = -1;
        assertThrows(RepackException.class, () -> PaletteRepacker.pack(negative, 4));
        assertThrows(RepackException.class, () -> PaletteRepacker.pack(new int[4095], 4));
        assertThrows(RepackException.class, () -> PaletteRepacker.pack(null, 4));
    }

    // ------------------------------------------------------------------
    // readData (NBT-level validation)
    // ------------------------------------------------------------------

    @Test
    void readDataAbsentForSingleEntryPalette() {
        assertNull(PaletteRepacker.readData(null, 1));
    }

    @Test
    void readDataRejectsMissingOrWrongType() {
        assertThrows(RepackException.class, () -> PaletteRepacker.readData(null, 5));
        assertThrows(
                RepackException.class,
                () -> PaletteRepacker.readData(net.minecraft.nbt.IntTag.valueOf(1), 5));
        long[] good = new long[PaletteRepacker.longCountFor(5)];
        assertThrows(
                RepackException.class,
                () -> PaletteRepacker.readData(new net.minecraft.nbt.LongArrayTag(good), 5));
        assertThrows(
                RepackException.class,
                () -> PaletteRepacker.readData(new net.minecraft.nbt.LongArrayTag(Arrays.copyOf(good, good.length - 1)), 5));
    }

    // ------------------------------------------------------------------
    // canonicalize + repack
    // ------------------------------------------------------------------

    private static BlockStateTag state(String id, String... props) {
        java.util.Map<String, net.minecraft.nbt.Tag> map = new java.util.LinkedHashMap<>();
        for (String p : props) {
            String[] kv = p.split("=", 2);
            map.put(kv[0], net.minecraft.nbt.StringTag.valueOf(kv[1]));
        }
        return BlockStateTag.of(id, map);
    }

    @Test
    void canonicalizeNoDuplicatesIsIdentity() {
        List<BlockStateTag> in = List.of(state("a:one"), state("a:two"), state("a:three"));
        PaletteRepacker.CanonicalResult r = PaletteRepacker.canonicalize(in);
        assertEquals(3, r.newPalette().size());
        assertArrayEquals(new int[] {0, 1, 2}, r.remap());
        assertTrue(PaletteRepacker.fastPathPossible(r));
    }

    @Test
    void canonicalizeCollapsesDuplicatesInFirstOccurrenceOrder() {
        // 4 entries, entry 3 duplicates entry 1, entry 2 duplicates entry 0
        List<BlockStateTag> in = List.of(state("a:x"), state("a:y"), state("a:x"), state("a:y"));
        PaletteRepacker.CanonicalResult r = PaletteRepacker.canonicalize(in);
        assertEquals(2, r.newPalette().size());
        assertEquals(state("a:x"), r.newPalette().get(0));
        assertEquals(state("a:y"), r.newPalette().get(1));
        assertArrayEquals(new int[] {0, 1, 0, 1}, r.remap());
        assertTrue(r.duplicatesCollapsed());
        assertTrue(!PaletteRepacker.fastPathPossible(r));
    }

    @Test
    void sameIdDifferentPropertiesAreNotCollapsed() {
        List<BlockStateTag> in = List.of(state("a:x", "open=true"), state("a:x", "open=false"));
        PaletteRepacker.CanonicalResult r = PaletteRepacker.canonicalize(in);
        assertEquals(2, r.newPalette().size());
        assertArrayEquals(new int[] {0, 1}, r.remap());
        assertTrue(PaletteRepacker.fastPathPossible(r));
    }

    @Test
    void repackFourToOneMergesAllPositions() {
        // 4-entry palette (4 bits, 256 longs); entries 2 and 3 both migrate to entry 0's state.
        List<BlockStateTag> oldPalette = List.of(state("a:x"), state("a:y"), state("b:old2"), state("b:old3"));
        int[] positions = new int[4096];
        for (int k = 0; k < 4096; k++) {
            positions[k] = k % 4;
        }
        long[] oldData = PaletteRepacker.pack(positions, 4);
        // transformed: old2/old3 become a:x (entry 0)
        List<BlockStateTag> transformed = List.of(state("a:x"), state("a:y"), state("a:x"), state("a:x"));
        PaletteRepacker.CanonicalResult canonical = PaletteRepacker.canonicalize(transformed);
        assertEquals(2, canonical.newPalette().size());
        assertArrayEquals(new int[] {0, 1, 0, 0}, canonical.remap());

        long[] newData = PaletteRepacker.repack(oldPalette, oldData, canonical);
        assertEquals(PaletteRepacker.longCountFor(4), newData.length); // 2 entries => still 4 bits

        int[] newValues = PaletteRepacker.unpack(newData, 4);
        for (int k = 0; k < 4096; k++) {
            int old = positions[k];
            int expected = canonical.remap()[old];
            assertEquals(expected, newValues[k], "position " + k);
        }
    }

    @Test
    void repackTwoToOneDropsDataField() {
        List<BlockStateTag> oldPalette = List.of(state("a:x"), state("b:old"));
        int[] positions = new int[4096];
        for (int k = 0; k < 4096; k++) {
            positions[k] = k % 2;
        }
        long[] oldData = PaletteRepacker.pack(positions, 4);
        List<BlockStateTag> transformed = List.of(state("a:x"), state("a:x"));
        PaletteRepacker.CanonicalResult canonical = PaletteRepacker.canonicalize(transformed);
        assertEquals(1, canonical.newPalette().size());
        long[] newData = PaletteRepacker.repack(oldPalette, oldData, canonical);
        assertNull(newData, "single-state section must omit the data field");
    }

    @Test
    void repackShrinksWidthAcrossSixteenBoundary() {
        // 17 entries (5 bits) collapse to 16 entries (4 bits): data layout changes entirely.
        List<BlockStateTag> oldPalette = new ArrayList<>();
        for (int i = 0; i < 17; i++) {
            oldPalette.add(state("ns:s" + i));
        }
        int[] positions = new int[4096];
        Random rnd = new Random(7);
        for (int k = 0; k < 4096; k++) {
            positions[k] = rnd.nextInt(17);
        }
        long[] oldData = PaletteRepacker.pack(positions, 5);
        assertEquals(PaletteRepacker.longCountFor(5), oldData.length);

        // entry 16 duplicates entry 0 after migration
        List<BlockStateTag> transformed = new ArrayList<>(oldPalette);
        transformed.set(16, state("ns:s0"));
        PaletteRepacker.CanonicalResult canonical = PaletteRepacker.canonicalize(transformed);
        assertEquals(16, canonical.newPalette().size());
        assertTrue(canonical.duplicatesCollapsed());

        long[] newData = PaletteRepacker.repack(oldPalette, oldData, canonical);
        assertEquals(PaletteRepacker.longCountFor(4), newData.length, "16 entries must serialize at 4 bits");
        int[] newValues = PaletteRepacker.unpack(newData, 4);
        for (int k = 0; k < 4096; k++) {
            assertEquals(canonical.remap()[positions[k]], newValues[k], "position " + k);
        }
    }

    @Test
    void repackExpandsWidthFromOneToTwo() {
        // single-state section (no data) gains a second state
        List<BlockStateTag> oldPalette = List.of(state("a:x"));
        List<BlockStateTag> transformed = List.of(state("a:x"), state("a:y"));
        PaletteRepacker.CanonicalResult canonical = PaletteRepacker.canonicalize(transformed);
        long[] newData = PaletteRepacker.repack(oldPalette, null, canonical);
        assertNotNull(newData);
        assertEquals(PaletteRepacker.longCountFor(4), newData.length);
        int[] newValues = PaletteRepacker.unpack(newData, 4);
        for (int k = 0; k < 4096; k++) {
            assertEquals(0, newValues[k], "all old positions were entry 0");
        }
    }

    @Test
    void globalModeLargePaletteRoundTrip() {
        // n > 256: serialized data still holds palette indices 0..n-1
        int n = 1000;
        int bits = PaletteRepacker.widthFor(n); // 10
        int[] positions = new int[4096];
        Random rnd = new Random(99);
        for (int k = 0; k < 4096; k++) {
            positions[k] = rnd.nextInt(n);
        }
        long[] packed = PaletteRepacker.pack(positions, bits);
        assertEquals(PaletteRepacker.longCountFor(bits), packed.length);
        int[] unpacked = PaletteRepacker.unpack(packed, bits);
        assertArrayEquals(positions, unpacked);
    }
}
