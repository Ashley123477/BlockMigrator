package com.ashley.blockmigrator.command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.*;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.ModList;
import java.nio.file.Path;

/** Export only: offline transaction tooling commits these files after the server stops. */
public final class FlashNpcExportCommand {
    public static LiteralArgumentBuilder<CommandSourceStack> node() {
        return Commands.literal("flashnpc-export").requires(s->s.hasPermission(4))
            .then(Commands.argument("workspace",StringArgumentType.string()).executes(ctx->{
                var source=ctx.getSource();
                if(!ModList.get().isLoaded("customnpcs")) {source.sendFailure(Component.literal("Installed CustomNPCs is required for native serialization."));return 0;}
                try {
                    Path root=Path.of(StringArgumentType.getString(ctx,"workspace")).toAbsolutePath().normalize();
                    com.ashley.blockmigrator.migration.compat.FlashNpcExport.export(source.getServer().overworld(),root,root.resolve("reports/flashnpcs-20261007"));
                    source.sendSuccess(()->Component.literal("NPC export complete. Stop this isolated server before applying the offline transaction."),false);return 1;
                }catch(Exception error){source.sendFailure(Component.literal("NPC export failed: "+error));return 0;}
            }));
    }
}
