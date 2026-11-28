package com.ashley.blockmigrator.migration;

import com.ashley.blockmigrator.BlockMigrator;
import com.ashley.blockmigrator.migration.compile.CompiledMigrationSet;
import com.ashley.blockmigrator.migration.palette.PaletteRepacker;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.io.IOException;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Uncapped, streamed coordinates of IDs still unresolved AFTER migration, before decoding. */
public final class MissingBlockLog {
    private MissingBlockLog() {}
    private static final Object LOCK = new Object();
    public static void record(Path world, String dimension, int chunkX, int chunkZ,
            CompoundTag chunk, CompiledMigrationSet set, List<String> warnings) {
        if (!set.globalMissingDetectionEnabled()) return;
        StringBuilder rows = new StringBuilder();
        for (Tag raw : chunk.getList("sections", Tag.TAG_COMPOUND)) {
            CompoundTag section = (CompoundTag) raw;
            CompoundTag states = section.getCompound("block_states");
            var palette = states.getList("palette", Tag.TAG_COMPOUND);
            if (palette.isEmpty()) continue;
            boolean[] missing = new boolean[palette.size()];
            boolean any = false;
            for (int i = 0; i < palette.size(); i++) {
                String id = palette.getCompound(i).getString("Name");
                missing[i] = !id.isEmpty() && !set.isModern(id);
                any |= missing[i];
            }
            if (!any) continue;
            try {
                int[] indices = palette.size() == 1 ? new int[4096]
                        : PaletteRepacker.unpack(states.getLongArray("data"), PaletteRepacker.widthFor(palette.size()));
                for (int i = 0; i < 4096; i++) {
                    int index = indices[i];
                    if (index < 0 || index >= missing.length) throw new IllegalArgumentException("invalid palette index");
                    if (missing[index]) row(rows, dimension, "block", palette.getCompound(index).getString("Name"),
                            chunkX * 16 + (i & 15), section.getInt("Y") * 16 + (i >> 8), chunkZ * 16 + ((i >> 4) & 15));
                }
            } catch (RuntimeException e) {
                rows.append(dimension).append("\tmalformed_section\t").append(chunkX).append(',')
                        .append(section.getInt("Y")).append(',').append(chunkZ).append('\t').append(e.getMessage()).append('\n');
            }
        }
        for (Tag raw : chunk.getList("block_entities", Tag.TAG_COMPOUND)) {
            CompoundTag entity = (CompoundTag) raw;
            String id = entity.getString("id");
            // Vanilla LevelChunk.promotePendingBlockEntity handles this exact sentinel by
            // creating the block's native entity. It is not an unregistered mod entity ID.
            // Leave the record intact; vanilla still diagnoses an invalid associated block.
            if (!id.isEmpty() && !"DUMMY".equals(id) && !set.compatibility().entityIds().contains(id)) {
                row(rows, dimension, "block_entity", id, entity.getInt("x"), entity.getInt("y"), entity.getInt("z"));
            }
            if (id.startsWith("framedblocks:")) {
                for (String slot : List.of("", "_two")) {
                    CompoundTag material = entity.contains("camo" + slot)
                            ? entity.getCompound("camo" + slot).getCompound("state") : entity.getCompound("camo_state" + slot);
                    String materialId = material.getString("Name");
                    if (!materialId.isEmpty() && !set.isModern(materialId)) {
                        row(rows, dimension, "frame_material" + slot, materialId, entity.getInt("x"), entity.getInt("y"), entity.getInt("z"));
                    }
                }
            }
        }
        for (String warning : warnings) rows.append(dimension).append("\twarning\tchunk=").append(chunkX)
                .append(',').append(chunkZ).append('\t').append(warning.replace('\n', ' ')).append('\n');
        if (rows.isEmpty()) return;
        synchronized (LOCK) {
            try {
                Path log = world.resolve("blockmigrator-missing-locations.log");
                Files.writeString(log, "# observed " + java.time.Instant.now() + "\n" + rows,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException e) {
                BlockMigrator.LOGGER.error("Could not write missing-block coordinate log", e);
            }
        }
    }
    private static void row(StringBuilder out, String dimension, String kind, String id, int x, int y, int z) {
        out.append(dimension).append('\t').append(kind).append('\t').append(id).append('\t')
                .append(x).append('\t').append(y).append('\t').append(z).append('\n');
    }
}
