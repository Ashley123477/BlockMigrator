package com.ashley.blockmigrator.migration.palette;

import com.ashley.blockmigrator.migration.state.BlockStateTag;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Pure, side-effect-free implementation of the 1.21.1 chunk-section block-state palette storage
 * format, plus the canonicalisation/repacking needed when migration changes the palette.
 *
 * <h2>Verified 1.21.1 format (from {@code PalettedContainer}, {@code SimpleBitStorage},
 * {@code ChunkSerializer})</h2>
 *
 * <p>A section's {@code block_states} compound holds:
 *
 * <ul>
 *   <li>{@code palette}: a list of {@code {Name, Properties?}} compounds, one per distinct state
 *       ({@code n} entries, {@code n >= 1});
 *   <li>{@code data}: a long array encoding all 4,096 positions. <strong>Absent when {@code n ==
 *       1}</strong> (single-state section).
 * </ul>
 *
 * <h2>Bit layout (verified against {@code PalettedContainer.Strategy.SECTION_STATES} and
 * {@code SimpleBitStorage})</h2>
 *
 * <p>Let {@code n} be the palette entry count. The serialized bit width per value is:
 *
 * <table>
 *   <caption>serialized width</caption>
 *   <tr><td>{@code n == 1}</td><td>0 bits — the {@code data} field is omitted (zero-bit storage)</td></tr>
 *   <tr><td>{@code 2 <= n <= 16}</td><td>4 bits (vanilla's LinearPalette always serializes 4-bit indices)</td></tr>
 *   <tr><td>{@code 17 <= n <= 256}</td><td>{@code ceillog2(n)} bits (HashMapPalette)</td></tr>
 *   <tr><td>{@code n > 256}</td><td>{@code ceillog2(n)} bits (global-palette mode; {@code data} values
 *       are still palette <em>indices</em> 0..n-1 — the registry id is derived at decode time, so
 *       the on-disk layout is identical to the hashmap case)</td></tr>
 * </table>
 *
 * <p>Within each long, value {@code k} occupies bits {@code (k mod valuesPerLong) * bits} of long
 * {@code k / valuesPerLong}, with {@code valuesPerLong = 64 / bits} (integer division). Values
 * never span across longs. The long count must be exactly {@code ceil(4096 / valuesPerLong)},
 * otherwise vanilla's {@code SimpleBitStorage} constructor throws during decode.
 *
 * <p>All bit manipulation in this mod lives in this class. Everything here is pure and heavily
 * unit-tested, including round-trips cross-checked against vanilla's own {@code
 * PalettedContainer} codec.
 */
public final class PaletteRepacker {
    /** Positions per section (16x16x16). */
    public static final int SECTION_SIZE = 4096;

    private PaletteRepacker() {}

    /** Malformed palette data (wrong long count, out-of-range value, ...). */
    public static final class RepackException extends RuntimeException {
        public RepackException(String message) {
            super(message);
        }
    }

    // ------------------------------------------------------------------
    // width rules (mirror of PalettedContainer.Strategy.SECTION_STATES)
    // ------------------------------------------------------------------

    /**
     * The serialized bit width for a palette with the given number of entries.
     *
     * @throws RepackException when the palette size is outside 1..4096
     */
    public static int widthFor(int paletteSize) {
        if (paletteSize < 1 || paletteSize > SECTION_SIZE) {
            throw new RepackException("palette size out of range: " + paletteSize);
        }
        if (paletteSize == 1) {
            return 0; // single-value section: zero-bit storage, no data field
        }
        if (paletteSize <= 16) {
            return 4; // LinearPalette: always 4 bits for 2..16 entries
        }
        return ceilLog2(paletteSize); // HashMapPalette (17..256) and global mode (>256)
    }

    /** {@code 0,1,2,3,4,4,5,4,4,4,5,...} — smallest b with 2^b >= n. */
    public static int ceilLog2(int n) {
        if (n <= 1) {
            return 0;
        }
        return 32 - Integer.numberOfLeadingZeros(n - 1);
    }

    /** Values per long for a given bit width. */
    public static int valuesPerLong(int bits) {
        if (bits < 1 || bits > 63) {
            throw new RepackException("bad bit width: " + bits);
        }
        return 64 / bits;
    }

    /** Exact number of longs required to store {@code SECTION_SIZE} values at the given width. */
    public static int longCountFor(int bits) {
        if (bits < 1) {
            throw new RepackException("bad bit width: " + bits);
        }
        int vpl = valuesPerLong(bits);
        return (SECTION_SIZE + vpl - 1) / vpl;
    }

    // ------------------------------------------------------------------
    // unpack / pack
    // ------------------------------------------------------------------

    /**
     * Decodes all 4,096 values from the packed {@code data} longs.
     *
     * @throws RepackException when {@code data.length} does not match the required count
     */
    public static int[] unpack(long[] data, int bits) {
        if (data == null) {
            throw new RepackException("null data");
        }
        int expected = longCountFor(bits);
        if (data.length != expected) {
            throw new RepackException("data has " + data.length + " longs but " + expected + " expected for " + bits + "-bit palette");
        }
        int[] out = new int[SECTION_SIZE];
        long mask = (1L << bits) - 1L;
        int vpl = valuesPerLong(bits);
        for (int g = 0; g < data.length; g++) {
            long l = data[g];
            int base = g * vpl;
            int count = Math.min(vpl, SECTION_SIZE - base);
            for (int t = 0; t < count; t++) {
                out[base + t] = (int) (l >>> (t * bits) & mask);
            }
        }
        return out;
    }

    /**
     * Encodes 4,096 values into the packed long layout. Values must be {@code < 2^bits}.
     *
     * @throws RepackException when a value does not fit the width
     */
    public static long[] pack(int[] values, int bits) {
        if (values == null || values.length != SECTION_SIZE) {
            throw new RepackException("values length must be " + SECTION_SIZE);
        }
        long[] out = new long[longCountFor(bits)];
        long mask = (1L << bits) - 1L;
        int vpl = valuesPerLong(bits);
        for (int g = 0; g < out.length; g++) {
            long l = 0L;
            int base = g * vpl;
            int count = Math.min(vpl, SECTION_SIZE - base);
            for (int t = 0; t < count; t++) {
                int v = values[base + t];
                if (v < 0 || v >= (1 << bits)) {
                    throw new RepackException("value " + v + " at position " + (base + t) + " does not fit " + bits + " bits");
                }
                l |= ((long) v & mask) << (t * bits);
            }
            out[g] = l;
        }
        return out;
    }

    // ------------------------------------------------------------------
    // canonicalisation + repack
    // ------------------------------------------------------------------

    /**
     * Result of canonicalising transformed palette entries: the new palette (first-occurrence
     * order of distinct transformed states), the old-index → new-index remap, and whether the
     * packed data needs rewriting.
     */
    public record CanonicalResult(
            List<BlockStateTag> newPalette,
            int[] remap,
            boolean indicesUnchanged,
            boolean duplicatesCollapsed) {}

    /**
     * Builds the canonical new palette from the transformed states.
     *
     * <p>Equality is full serialized-state equality (id + canonical properties): two states with
     * the same id but different properties are never collapsed.
     *
     * @param transformed the transformed palette states, parallel to the old palette
     */
    public static CanonicalResult canonicalize(List<BlockStateTag> transformed) {
        int n = transformed.size();
        if (n < 1) {
            throw new RepackException("empty palette");
        }
        int[] remap = new int[n];
        List<BlockStateTag> newPalette = new ArrayList<>(n);
        // BlockStateTag has deterministic equals/hashCode; instances are freshly built per
        // section, so value equality (not identity) is exactly what we want.
        Map<BlockStateTag, Integer> index = new java.util.HashMap<>(n * 2);
        boolean indicesUnchanged = true;
        for (int i = 0; i < n; i++) {
            BlockStateTag t = transformed.get(i);
            Integer existing = index.get(t);
            if (existing == null) {
                existing = newPalette.size();
                index.put(t, existing);
                newPalette.add(t);
            }
            remap[i] = existing;
            if (existing != i) {
                indicesUnchanged = false;
            }
        }
        boolean duplicatesCollapsed = newPalette.size() < n;
        // When all transformed states are distinct, first-occurrence order equals the original
        // order, so remap is the identity and the fast path is available.
        return new CanonicalResult(List.copyOf(newPalette), remap, indicesUnchanged && !duplicatesCollapsed, duplicatesCollapsed);
    }

    /**
     * Full repack: decode old packed data, apply the canonical remap, re-encode with the new
     * palette's width.
     *
     * @param oldPalette the old palette (used to derive the old width; may differ from the
     *     transformed list's size only via canonicalization)
     * @param oldData the old packed longs, or null for a single-entry palette (zero-bit storage)
     * @param canonical result of {@link #canonicalize(List)}
     * @return the new packed longs, or null when the new palette is a single state
     */
    public static long[] repack(List<BlockStateTag> oldPalette, long[] oldData, CanonicalResult canonical) {
        int n = oldPalette.size();
        int oldWidth = widthFor(n);
        int[] oldValues;
        if (oldWidth == 0) {
            oldValues = new int[SECTION_SIZE]; // all zero
        } else {
            if (oldData == null) {
                throw new RepackException("palette of size " + n + " requires a data field");
            }
            oldValues = unpack(oldData, oldWidth);
        }
        int[] newValues = new int[SECTION_SIZE];
        int[] remap = canonical.remap();
        for (int k = 0; k < SECTION_SIZE; k++) {
            newValues[k] = remap[oldValues[k]];
        }
        int m = canonical.newPalette().size();
        int newWidth = widthFor(m);
        if (newWidth == 0) {
            return null; // single-state section: data field omitted
        }
        return pack(newValues, newWidth);
    }

    /**
     * True when the fast path may be used: transformed entries are all distinct (so the palette
     * keeps its size and width and every old index stays valid) — the caller may then rewrite
     * only the palette entry tags and leave the packed data untouched.
     */
    public static boolean fastPathPossible(CanonicalResult canonical) {
        return canonical.indicesUnchanged() && !canonical.duplicatesCollapsed();
    }

    // ------------------------------------------------------------------
    // helpers for building/inspecting section NBT (kept here so all palette
    // knowledge lives in one place)
    // ------------------------------------------------------------------

    /**
     * Reads the packed data of a section's {@code block_states} compound, returning null for a
     * single-entry palette. Throws {@link RepackException} on malformed input.
     */
    public static long[] readData(net.minecraft.nbt.Tag dataTag, int paletteSize) {
        int width = widthFor(paletteSize);
        if (width == 0) {
            return null; // data is ignored by vanilla for single-entry palettes
        }
        if (dataTag == null) {
            throw new RepackException("palette of size " + paletteSize + " is missing its data field");
        }
        if (!(dataTag instanceof net.minecraft.nbt.LongArrayTag lat)) {
            throw new RepackException("data field is not a long array (tag id " + dataTag.getId() + ")");
        }
        long[] data = lat.getAsLongArray();
        // validate length early (unpack re-validates)
        int expected = longCountFor(width);
        if (data.length != expected) {
            throw new RepackException(
                    "data has " + data.length + " longs but " + expected + " expected for " + width + "-bit palette");
        }
        return data;
    }
}
