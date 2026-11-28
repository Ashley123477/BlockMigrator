package com.ashley.blockmigrator;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Common configuration for BlockMigrator.
 *
 * <p>Migration packs themselves live in {@code config/blockmigrator/migrations/*.json} (see
 * {@code IMPLEMENTATION_REPORT.md}); this config only controls engine behavior.
 */
public class Config {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.BooleanValue ENABLED = BUILDER
            .comment(
                    "Master switch for block migration. When false, no chunk is ever touched.",
                    "Packs are still loaded and validated (so /blockmigrator list keeps working).")
            .define("enabled", true);

    public static final ModConfigSpec.BooleanValue VERBOSE_CHUNK_LOGGING = BUILDER
            .comment(
                    "Log one debug line per migrated section (chunk, section Y, entry/position counts).",
                    "Useful when verifying a world migration; disable for normal operation.")
            .define("verboseChunkLogging", false);

    public static final ModConfigSpec.BooleanValue FLASH_NPC_STARTUP_MIGRATION = BUILDER
            .comment("Convert this city's archived FlashNPCs and linked resources transactionally before level load.",
                    "Requires CustomNPCs, permanent CrimeAdditions NPC support and FTB Quests/Library/Teams.",
                    "Backups and journal are retained in world/blockmigrator-flashnpcs. Interrupted runs resume before chunks load.",
                    "Disabling this while legacy NPCs or a pending transaction remain stops startup to preserve them.")
            .define("flashNpcStartupMigration", true);

    public static final ModConfigSpec.BooleanValue FIRST_LAUNCH_CORPSE_CLEANUP = BUILDER
            .comment("Remove saved corpse:corpse entities across this city's dimensions once, before level load.",
                    "Only the verified city world is eligible. Backups and completion journal are retained in world/blockmigrator-corpse-cleanup-v1.",
                    "Later deaths are untouched. Interrupted cleanup resumes before chunks can load.")
            .define("firstLaunchCorpseCleanup", true);

    public static final ModConfigSpec.IntValue MAX_CHUNK_SAMPLES = BUILDER
            .comment(
                    "Maximum number of chunk samples kept per encountered legacy id in the",
                    "encounter report. 0 disables chunk samples (ids and counts are still tracked).",
                    "Keep this small: each sample stores dimension, chunk coordinates and section Ys.")
            .defineInRange("maxChunkSamples", 10, 0, 1000);

    public static final ModConfigSpec.ConfigValue<String> REPORT_PATH = BUILDER
            .comment(
                    "Where the JSON migration report is written (relative to the game directory",
                    "or an absolute path). Written on server stop and on /blockmigrator report.")
            .define("reportPath", "logs/blockmigrator_migration_report.json");

    public static final ModConfigSpec.BooleanValue WRITE_REPORT_ON_STOP = BUILDER
            .comment("Write the migration report automatically when the server stops.")
            .define("writeReportOnStop", true);

    public static final ModConfigSpec.ConfigValue<String> GLOBAL_MISSING_POLICY = BUILDER
            .comment(
                    "Policy for globally missing block ids: ids that no migration pack knows "
                            + "about AND that are absent from the current 1.21.1 registry "
                            + "(any namespace; classified GLOBAL_MISSING). 1.21.1 decodes such "
                            + "ids to air when the chunk loads.",
                    "REPORT (default): record the encounter in the report, leave the chunk as-is.",
                    "REPLACE_WITH_FALLBACK: record the encounter and replace the serialized "
                            + "state with globalMissingFallback (visible marker block instead "
                            + "of an invisible air hole; intended for test worlds).",
                    "ABORT_CHUNK: leave the whole chunk untouched (nothing in it is migrated).",
                    "The choice is re-evaluated on every /blockmigrator reload and server start.")
            .define("globalMissingPolicy", "REPORT");

    public static final ModConfigSpec.ConfigValue<String> GLOBAL_MISSING_FALLBACK = BUILDER
            .comment(
                    "Fallback block id used when globalMissingPolicy = REPLACE_WITH_FALLBACK. "
                            + "Must exist in the current registry (validated at compile time; "
                            + "an invalid value downgrades the policy to REPORT).")
            .define("globalMissingFallback", "minecraft:barrier");

    static final ModConfigSpec SPEC = BUILDER.build();
}
