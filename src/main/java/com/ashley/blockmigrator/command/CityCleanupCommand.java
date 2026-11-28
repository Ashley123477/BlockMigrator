package com.ashley.blockmigrator.command;

import com.ashley.blockmigrator.cleanup.CityCleanup;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.LevelResource;

public final class CityCleanupCommand {
    private CityCleanupCommand() {}

    public static LiteralArgumentBuilder<CommandSourceStack> node() {
        return Commands.literal("cleanup").requires(source -> source.hasPermission(4))
                .then(Commands.literal("preview").executes(ctx -> execute(ctx.getSource(), "preview")))
                .then(Commands.literal("confirm").executes(ctx -> execute(ctx.getSource(), "confirm")))
                .then(Commands.literal("cancel").executes(ctx -> execute(ctx.getSource(), "cancel")));
    }

    private static int execute(CommandSourceStack source, String action) {
        var root = source.getServer().getWorldPath(LevelResource.ROOT);
        try {
            String message;
            switch (action) {
                case "preview" -> {
                    var plan = CityCleanup.preview(root);
                    message = "City cleanup preview: keep " + CityCleanup.BOUNDS + "; remove "
                            + plan.files().size() + " outside overworld files (" + plan.bytes() + " bytes). "
                            + "List: world/blockmigrator-cleanup/preview.txt. Other dimensions untouched. "
                            + "Run /blockmigrator cleanup confirm to queue verified backups and cleanup on next startup.";
                }
                case "confirm" -> {
                    CityCleanup.queue(root);
                    message = "City cleanup queued. Stop/save normally, then restart. Actual files are rescanned before level load; "
                            + "all affected files are backed up and verified before removal. Install the CrimeAdditions generation limit "
                            + "before that restart to keep outside terrain from returning. The vanilla border alone does not prevent generation.";
                }
                default -> {
                    CityCleanup.cancel(root);
                    message = "Queued city cleanup cancelled. No region files changed.";
                }
            }
            source.sendSuccess(() -> Component.literal(message), true);
            return 1;
        } catch (Exception ex) {
            source.sendFailure(Component.literal("City cleanup: " + ex.getMessage()));
            return 0;
        }
    }
}
