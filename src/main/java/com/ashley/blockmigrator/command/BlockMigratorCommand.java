package com.ashley.blockmigrator.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.ashley.blockmigrator.BlockMigrator;
import com.ashley.blockmigrator.MigrationManager;
import com.ashley.blockmigrator.migration.EncounterReporter;
import com.ashley.blockmigrator.migration.MigrationClass;
import com.ashley.blockmigrator.migration.compile.CompiledMigrationSet;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema.ParseError;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;

/**
 * Operator commands (permission level 2):
 *
 * <ul>
 *   <li>{@code /blockmigrator list} — loaded packs, active state, rule counts;
 *   <li>{@code /blockmigrator validate} — parse/validation diagnostics of the last compile;
 *   <li>{@code /blockmigrator stats} — aggregate migration statistics;
 *   <li>{@code /blockmigrator encountered [class] [page]} — per-id encounter detail (paginated);
 *       {@code /blockmigrator encountered GLOBAL_MISSING} lists ids absent from the current
 *       registry (any namespace) that no pack claims;
 *   <li>{@code /blockmigrator missing [page]} — shortcut for {@code encountered GLOBAL_MISSING};
 *   <li>{@code /blockmigrator reload} — rescan packs, recompile, republish, write the report.
 * </ul>
 */
public final class BlockMigratorCommand {
    private static final int PAGE_SIZE = 20;

    private BlockMigratorCommand() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("blockmigrator")
                .requires(source -> source.hasPermission(2))
                .then(CityCleanupCommand.node())
                .then(TemplateFinalizationCommand.node())
                .then(FlashNpcExportCommand.node())
                .then(Commands.literal("list")
                        .executes(ctx -> list(ctx.getSource())))
                .then(Commands.literal("validate")
                        .executes(ctx -> validate(ctx.getSource())))
                .then(Commands.literal("stats")
                        .executes(ctx -> stats(ctx.getSource())))
                .then(Commands.literal("encountered")
                        .executes(ctx -> encountered(ctx.getSource(), null, 0))
                        .then(Commands.argument("class", StringArgumentType.word())
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
                                        classNames(), builder))
                                .executes(ctx -> encountered(ctx.getSource(), classArg(ctx), 0))
                                .then(Commands.argument("page", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0))
                                        .executes(ctx -> encountered(
                                                ctx.getSource(), classArg(ctx),
                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "page"))))))
                .then(Commands.literal("missing")
                        .executes(ctx -> encountered(ctx.getSource(), MigrationClass.GLOBAL_MISSING.name(), 0))
                        .then(Commands.argument("page", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0))
                                .executes(ctx -> encountered(
                                        ctx.getSource(), MigrationClass.GLOBAL_MISSING.name(),
                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "page")))))
                .then(Commands.literal("reload")
                        .executes(ctx -> reload(ctx.getSource()))));
    }

    private static String classArg(CommandContext<CommandSourceStack> ctx) {
        String s = StringArgumentType.getString(ctx, "class");
        MigrationClass c = MigrationClass.parseLenient(s);
        if (c == MigrationClass.UNCLASSIFIED && !s.equalsIgnoreCase("UNCLASSIFIED")) {
            return null;
        }
        return c.name();
    }

    private static List<String> classNames() {
        List<String> names = new ArrayList<>();
        for (MigrationClass c : MigrationClass.values()) {
            if (c != MigrationClass.UNRECOGNIZED) {
                names.add(c.name().toLowerCase(java.util.Locale.ROOT));
            }
        }
        return names;
    }

    // ------------------------------------------------------------------

    private static int list(CommandSourceStack source) {
        CompiledMigrationSet set = MigrationManager.INSTANCE.current();
        if (set == null) {
            source.sendFailure(Component.literal("No migration set is published. Run /blockmigrator reload.").withStyle(ChatFormatting.RED));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("BlockMigrator packs (" + set.packs().size() + "):"), true);
        for (CompiledMigrationSet.CompiledPackInfo p : set.packs()) {
            String status = p.active()
                    ? "ACTIVE: " + p.automaticRules() + " automatic rule(s), " + heldBackTotal(p) + " held-back id(s)"
                    : "INACTIVE: " + p.inactiveReason();
            source.sendSuccess(() -> Component.literal("  - " + p.id() + " v" + p.version() + " [" + p.source() + "] — " + status)
                    .withStyle(p.active() ? ChatFormatting.GREEN : ChatFormatting.YELLOW), false);
            if (!p.requiredMods().isEmpty()) {
                source.sendSuccess(() -> Component.literal("      required_mods: " + String.join(", ", p.requiredMods())), false);
            }
            if (p.description() != null && !p.description().isEmpty()) {
                source.sendSuccess(() -> Component.literal("      " + p.description()), false);
            }
        }
        return set.packs().size();
    }

    private static int heldBackTotal(CompiledMigrationSet.CompiledPackInfo p) {
        int n = 0;
        for (int v : p.heldBackCounts().values()) {
            n += v;
        }
        return n;
    }

    private static int validate(CommandSourceStack source) {
        List<ParseError> parseErrors = MigrationManager.INSTANCE.lastParseErrors();
        List<String> errors = MigrationManager.INSTANCE.lastErrors();
        List<String> warnings = MigrationManager.INSTANCE.lastWarnings();
        if (parseErrors.isEmpty() && errors.isEmpty() && warnings.isEmpty()) {
            source.sendSuccess(() -> Component.literal("All packs parsed and validated cleanly.").withStyle(ChatFormatting.GREEN), false);
            return 1;
        }
        for (ParseError e : parseErrors) {
            source.sendSuccess(() -> Component.literal("PARSE ERROR: " + e).withStyle(ChatFormatting.RED), false);
        }
        for (String e : errors) {
            source.sendSuccess(() -> Component.literal("ERROR: " + e).withStyle(ChatFormatting.RED), false);
        }
        for (String w : warnings) {
            source.sendSuccess(() -> Component.literal("WARNING: " + w).withStyle(ChatFormatting.YELLOW), false);
        }
        source.sendSuccess(() -> Component.literal(parseErrors.size() + " parse error(s), " + errors.size() + " validation error(s), "
                + warnings.size() + " warning(s) from the last compile."), false);
        return errors.isEmpty() ? 1 : 0;
    }

    private static int stats(CommandSourceStack source) {
        CompiledMigrationSet set = MigrationManager.INSTANCE.current();
        if (set == null) {
            source.sendFailure(Component.literal("No migration set is published.").withStyle(ChatFormatting.RED));
            return 0;
        }
        var st = set.statistics();
        source.sendSuccess(() -> Component.literal("BlockMigrator statistics:"), true);
        line(source, "chunks inspected", st.chunksInspected());
        line(source, "chunks changed", st.chunksChanged());
        line(source, "chunks aborted", st.chunksAborted());
        line(source, "sections inspected", st.sectionsInspected());
        line(source, "sections changed", st.sectionsChanged());
        line(source, "  fast-path sections", st.sectionsFastPath());
        line(source, "  repacked sections", st.sectionsRepacked());
        line(source, "palette entries inspected", st.paletteEntriesInspected());
        line(source, "palette entries transformed", st.paletteEntriesTransformed());
        line(source, "block positions transformed", st.blockPositionsTransformed());
        line(source, "FramedBlocks material slots migrated", st.framedMaterialsMigrated());
        line(source, "FramedBlocks missing material slots", st.framedMissingMaterialSlots());
        line(source, "signs migrated", st.signsMigrated());
        line(source, "block entity IDs migrated", st.blockEntityIdsMigrated());
        line(source, "properties dropped", st.propertiesDropped());
        line(source, "held-back encounters", st.heldBackEncounters());
        line(source, "unrecognized encounters (legacy, unused by current code)", st.unrecognizedEncounters());
        var enc = st.encounters();
        line(source, "global missing ids (absent from current registry, would decode to air)",
                enc == null ? 0 : enc.idCountForClass(MigrationClass.GLOBAL_MISSING));
        line(source, "global missing block occurrences", st.globalMissingOccurrences());
        line(source, "errors", st.errors());
        source.sendSuccess(() -> Component.literal("per class (block occurrences):"), false);
        for (var e : st.classBlockCountSnapshot().entrySet()) {
            line(source, "  " + e.getKey(), e.getValue());
        }
        line(source, "distinct ids encountered", enc.trackedIdCount());
        return 1;
    }

    private static void line(CommandSourceStack source, String label, long value) {
        source.sendSuccess(() -> Component.literal("  " + label + ": " + value), false);
    }

    private static int encountered(CommandSourceStack source, String classFilter, int page) {
        CompiledMigrationSet set = MigrationManager.INSTANCE.current();
        if (set == null) {
            source.sendFailure(Component.literal("No migration set is published.").withStyle(ChatFormatting.RED));
            return 0;
        }
        var enc = set.statistics().encounters();
        var grouped = enc.groupedByClass();
        if (classFilter != null) {
            MigrationClass cls;
            try {
                cls = MigrationClass.valueOf(classFilter);
            } catch (IllegalArgumentException e) {
                source.sendFailure(Component.literal("Unknown class: " + classFilter).withStyle(ChatFormatting.RED));
                return 0;
            }
            grouped = java.util.Map.of(cls, grouped.getOrDefault(cls, List.of()));
        }
        long totalIds = grouped.values().stream().mapToLong(List::size).sum();
        source.sendSuccess(() -> Component.literal("Encountered ids"
                + (classFilter != null ? " [" + classFilter + "]" : " (all classes)")
                + " — " + totalIds + " distinct id" + (totalIds == 1 ? "" : "s")), true);
        if (classFilter != null && classFilter.equalsIgnoreCase(MigrationClass.GLOBAL_MISSING.name())) {
            source.sendSuccess(() -> Component.literal("  these ids are ABSENT from the current registry and no migration pack "
                            + "knows them; 1.21.1 decodes them to AIR on chunk load. Occurrences count block positions.")
                    .withStyle(ChatFormatting.GRAY), false);
        }
        int totalPages = (int) Math.max(1, (totalIds + PAGE_SIZE - 1) / PAGE_SIZE);
        page = Math.max(1, Math.min(page, totalPages));
        final int pageShown = page;
        int shown = 0;
        for (var e : grouped.entrySet()) {
            List<EncounterReporter.EncounterRecord> records = e.getValue();
            for (EncounterReporter.EncounterRecord r : records) {
                int index = shown++;
                if (index >= (page - 1) * PAGE_SIZE && index < page * PAGE_SIZE) {
                    String chunks = r.samples().stream()
                            .map(s -> s.dimension() + " " + s.x() + "," + s.z() + " sections=" + s.sections())
                            .reduce((a, b) -> a + " | " + b)
                            .orElse("no samples");
                    source.sendSuccess(() -> Component.literal("  " + r.id()
                                    + "  [" + r.classification() + (r.policy() != null ? " / " + r.policy() : "") + "]"
                                    + "  x" + r.occurrences())
                            .withStyle(r.classification() == MigrationClass.SAFE_AUTO
                                    || r.classification() == MigrationClass.SAFE_AUTO_VISUAL_CHANGE ? ChatFormatting.GREEN : ChatFormatting.YELLOW), false);
                    if (!r.samples().isEmpty()) {
                        source.sendSuccess(() -> Component.literal("      " + chunks).withStyle(ChatFormatting.GRAY), false);
                    }
                }
            }
        }
        source.sendSuccess(() -> Component.literal("page " + pageShown + "/" + totalPages
                + " (" + totalIds + " distinct id" + (totalIds == 1 ? "" : "s") + ")"), false);
        return 1;
    }

    private static int reload(CommandSourceStack source) {
        boolean ok = MigrationManager.INSTANCE.reload("command");
        if (ok) {
            source.sendSuccess(() -> Component.literal("Migration set recompiled and published. Report written.")
                    .withStyle(ChatFormatting.GREEN), true);
        } else {
            source.sendFailure(Component.literal("Reload produced no usable set; the previous set (if any) is still in effect.")
                    .withStyle(ChatFormatting.RED));
        }
        BlockMigrator.writeReport("reload");
        return ok ? 1 : 0;
    }
}
