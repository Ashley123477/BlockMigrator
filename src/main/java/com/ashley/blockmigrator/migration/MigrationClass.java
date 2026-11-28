package com.ashley.blockmigrator.migration;

/**
 * Safety/audit classification of a legacy id. The {@code SAFE_*}/{@code MANUAL_REVIEW}/
 * {@code NEEDS_FALLBACK}/{@code UNCLASSIFIED} values are pack-supplied audit labels (they come
 * from the Chipped production mapping and are generic enough for other mods to reuse). The
 * {@code UNRECOGNIZED} and {@code GLOBAL_MISSING} values are assigned by the runtime itself;
 * the runtime treats every value as an opaque classification bucket for statistics and
 * encounter reporting.
 */
public enum MigrationClass {
    /** Strong mapping, auto-migrated by default. */
    SAFE_AUTO,

    /** Strong mapping whose modern art may differ slightly; auto-migrated, tracked separately. */
    SAFE_AUTO_VISUAL_CHANGE,

    /** Mapping that should be spot-checked; not auto-migrated in the initial configuration. */
    SAFE_SPOT_CHECK,

    /** Ambiguous historical identity; requires human review; not auto-migrated. */
    MANUAL_REVIEW,

    /** No approved modern counterpart exists; must not be silently replaced; not auto-migrated. */
    NEEDS_FALLBACK,

    /**
     * Legacy id with no rule or report-only entry at all and no modern block (observed at
     * runtime). Runtime-only. <em>Superseded by {@link #GLOBAL_MISSING}:</em> kept for
     * compatibility with older reports and parseLenient() input; the hot path no longer emits it.
     */
    UNRECOGNIZED,

    /**
     * A serialized block id that is claimed by <strong>no</strong> migration rule and
     * <strong>no</strong> held-back legacy entry in <strong>any</strong> namespace, and is
     * <strong>absent from the current modern block registry snapshot</strong> (observed at
     * runtime). In 1.21.1 such an id is silently decoded to {@code minecraft:air} by the
     * block-state codec, so the encounter report makes the loss explicit. Distinct from
     * {@code NEEDS_FALLBACK} (known unresolved): a GLOBAL_MISSING id is one no migration pack
     * knows about at all. Runtime-only — packs must not use it (see {@code MigrationValidator}).
     */
    GLOBAL_MISSING,

    /** Legacy id that has a report-only entry but no classification label. */
    UNCLASSIFIED;

    public static MigrationClass parseLenient(String s) {
        if (s == null) {
            return UNCLASSIFIED;
        }
        try {
            return valueOf(s.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return UNCLASSIFIED;
        }
    }
}
