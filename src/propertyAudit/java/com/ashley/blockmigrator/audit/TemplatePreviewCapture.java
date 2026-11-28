package com.ashley.blockmigrator.audit;

import com.ashley.blockmigrator.MigrationManager;
import com.ashley.blockmigrator.migration.compat.TemplateFinalizer;
import com.google.gson.GsonBuilder;
import java.nio.file.*;
import java.util.Map;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.datafix.DataFixTypes;

/** Template-only copied fixtures, registry loader exit before any server/world opens. */
final class TemplatePreviewCapture {
    static void run(Path game) throws Exception {
        Path root=Path.of(System.getProperty("template.audit.root")).toAbsolutePath().normalize();
        Path allowed=game.getParent().resolve("verification/template-finalization-1058/templates").normalize();
        if(!root.equals(allowed)||Files.exists(root.resolve("level.dat")))throw new IllegalStateException("Only template-only audit fixtures are allowed");
        if(!MigrationManager.INSTANCE.reload("isolated template audit") || !MigrationManager.INSTANCE.lastErrors().isEmpty()
                || !MigrationManager.INSTANCE.lastParseErrors().isEmpty())throw new IllegalStateException("Migration pack audit compile failed");
        var set=MigrationManager.INSTANCE.current();
        if(set==null)throw new IllegalStateException("No compiled migration set");
        if(set.totalAutomaticRules()==0)throw new IllegalStateException("Template audit requires full production migration rules");
        var result=TemplateFinalizer.run(root,set,tag -> DataFixTypes.STRUCTURE.updateToCurrentVersion(
                DataFixers.getDataFixer(),tag,NbtUtils.getDataVersion(tag,500)),false);
        var report=Map.of("scanned",result.scanned(),"wouldChange",result.changed(),"applied",false,"worldOpened",false);
        Path output=Path.of(System.getProperty("template.audit.output"));Files.createDirectories(output.getParent());
        Files.writeString(output,new GsonBuilder().setPrettyPrinting().create().toJson(report));
        System.out.println("TEMPLATE_PREVIEW_COMPLETE "+report);
    }
}
