package com.ashley.blockmigrator.migration;

/**
 * What the runtime does with a serialized state that matches a rule (or a report-only legacy id).
 *
 * <ul>
 *   <li>{@link #MIGRATE} — rewrite the serialized state to the rule's target.
 *   <li>{@link #REMOVED} — the legacy block was intentionally removed from the modern game; the
 *       serialized state is <em>not</em> auto-migrated (see encounter policies).
 *   <li>{@link #REPORT} — the legacy block is uncertain/ambiguous; it is recorded but not
 *       auto-migrated.
 * </ul>
 */
public enum MigrationAction {
    MIGRATE,
    REMOVED,
    REPORT;

    /** Case-insensitive parse; null when the value is not a known action. */
    public static MigrationAction parseLenient(String s) {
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
