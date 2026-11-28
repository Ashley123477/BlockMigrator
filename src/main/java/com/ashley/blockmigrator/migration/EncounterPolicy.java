package com.ashley.blockmigrator.migration;

/**
 * Policy applied at runtime when a held-back (non-automatic) legacy id is encountered in a chunk.
 *
 * <ul>
 *   <li>{@link #REPORT} — record the encounter (id, class, chunk, section) and leave the
 *       serialized state untouched. <strong>Note:</strong> in NeoForge 1.21.1 a serialized state
 *       whose block no longer exists is replaced with air (with a "recoverable error" log entry)
 *       when the vanilla palette codec decodes it, so a reported-but-left-alone id will still be
 *       lost on the next save of the chunk. This is vanilla behaviour; see the README for the
 *       backup workflow.
 *   <li>{@link #ABORT_CHUNK} — do not migrate the chunk at all (the whole chunk NBT is left
 *       untouched) and record the encounter.
 *   <li>{@link #REPLACE_WITH_FALLBACK} — rewrite the state to the pack's configured fallback
 *       block (a visible, deterministic placeholder) and record the encounter.
 * </ul>
 */
public enum EncounterPolicy {
    REPORT,
    ABORT_CHUNK,
    REPLACE_WITH_FALLBACK;

    /** Case-insensitive parse; null when the value is not a known policy. */
    public static EncounterPolicy parseLenient(String s) {
        if (s == null) {
            return null;
        }
        try {
            return valueOf(s.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
