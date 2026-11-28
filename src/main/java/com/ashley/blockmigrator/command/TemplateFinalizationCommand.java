package com.ashley.blockmigrator.command;

import com.ashley.blockmigrator.MigrationManager;
import com.ashley.blockmigrator.migration.compat.TemplateFinalizer;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.*;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.storage.LevelResource;

final class TemplateFinalizationCommand {
    static LiteralArgumentBuilder<CommandSourceStack> node() {
        return Commands.literal("finalize_templates")
            .executes(ctx->run(ctx.getSource(),false))
            // Preview is read-only (op 2); apply rewrites world files, so match cleanup's op 4.
            .then(Commands.literal("apply").requires(s->s.hasPermission(4)).executes(ctx->run(ctx.getSource(),true)));
    }
    private static int run(CommandSourceStack source,boolean apply) {
        var set=MigrationManager.INSTANCE.current();
        if(set==null){source.sendFailure(Component.literal("No active migration set"));return 0;}
        try {
            var result=TemplateFinalizer.run(source.getServer().getWorldPath(LevelResource.ROOT),set,
                tag->DataFixTypes.STRUCTURE.updateToCurrentVersion(source.getServer().getFixerUpper(),tag,NbtUtils.getDataVersion(tag,500)),apply);
            source.sendSuccess(()->Component.literal((apply?"Finalized ":"Preview: ")+result.changed()+" / "+result.scanned()+" templates. "
                +(result.backup()!=null?"Backup: "+result.backup():apply?"No files changed.":"Run /blockmigrator finalize_templates apply to persist converted templates with backups.")),true);
            return result.changed();
        }catch(Exception failure){source.sendFailure(Component.literal("Template finalization stopped: "+failure.getMessage()));return 0;}
    }
}
