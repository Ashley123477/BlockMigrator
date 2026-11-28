package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.migration.compile.CompiledMigrationSet;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.function.UnaryOperator;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.*;

/** One-time persistent export; no template migration code is required after removal. */
public final class TemplateFinalizer {
    private TemplateFinalizer() {}
    public record Result(int scanned,int changed,Path backup) {}
    public static Result run(Path world,CompiledMigrationSet set,UnaryOperator<CompoundTag> vanillaUpgrade,boolean apply) throws IOException {
        world=world.toAbsolutePath().normalize();
        if(world.toString().toLowerCase(Locale.ROOT).contains("server files 1.18.2"))throw new IOException("Original world is protected");
        record Pending(Path file,byte[] original,CompoundTag converted) {}
        var pending=new ArrayList<Pending>();int scanned=0;
        for(String namespace:List.of("cplots","calemicrime")) {
            Path root=world.resolve("generated").resolve(namespace).resolve("structures/plots");
            if(!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS))continue;
            try(var paths=Files.walk(root)) {
                for(Path file:paths.filter(p->p.toString().endsWith(".nbt")).sorted().toList()) {
                    if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||!file.toRealPath().startsWith(world.toRealPath()))throw new IOException("Unsafe template path "+file);
                    var original=NbtIo.readCompressed(file,NbtAccounter.unlimitedHeap());scanned++;
                    CompoundTag converted;
                    try {
                        var upgraded=vanillaUpgrade.apply(original.copy());
                        upgraded=TemplateNpcMigration.prepare(original,upgraded);
                        converted=StructureTemplateMigration.convertStrict(upgraded,set);
                    } catch (IllegalArgumentException failure) {
                        throw new IllegalArgumentException(world.relativize(file)+": "+failure.getMessage(),failure);
                    }
                    converted.putInt("DataVersion",SharedConstants.getCurrentVersion().getDataVersion().getVersion());
                    if(!converted.equals(original))pending.add(new Pending(file,Files.readAllBytes(file),converted));
                }
            }
        }
        if(!apply||pending.isEmpty())return new Result(scanned,pending.size(),null);
        Path backup=world.resolve("blockmigrator-finalization/templates-"+UUID.randomUUID());
        Files.createDirectories(backup);
        // Validate/convert every template first and back up every original before any replacement.
        for(var item:pending) {
            Path saved=backup.resolve(world.relativize(item.file()));Files.createDirectories(saved.getParent());Files.write(saved,item.original());
            if(!Arrays.equals(item.original(),Files.readAllBytes(saved)))throw new IOException("Template backup verification failed");
        }
        var committed=new ArrayList<Pending>();
        try {
            for(var item:pending) {
                if(!Arrays.equals(item.original(),Files.readAllBytes(item.file())))throw new IOException("Template changed during finalization: "+item.file());
                Path temporary=Files.createTempFile(item.file().getParent(),"blockmigrator-template-",".tmp");
                try {
                    NbtIo.writeCompressed(item.converted(),temporary);
                    if(!item.converted().equals(NbtIo.readCompressed(temporary,NbtAccounter.unlimitedHeap())))throw new IOException("Converted template verification failed");
                    Files.move(temporary,item.file(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                    committed.add(item);
                } finally { Files.deleteIfExists(temporary); }
            }
        } catch(IOException|RuntimeException failure) {
            for(var item:committed) {
                try {Files.write(item.file(),item.original());}catch(IOException rollback){failure.addSuppressed(rollback);}
            }
            throw new IOException("Finalization failed; originals backed up at "+backup+": "+failure.getMessage(),failure);
        }
        return new Result(scanned,pending.size(),backup);
    }
}
