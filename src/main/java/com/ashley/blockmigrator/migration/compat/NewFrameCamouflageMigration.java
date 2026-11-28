package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.migration.compile.CompiledMigrationSet;
import com.ashley.blockmigrator.migration.palette.PaletteRepacker;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import java.util.*;
import net.minecraft.nbt.*;

/** Creates camo data for formerly non-entity decorative blocks converted into frames. */
final class NewFrameCamouflageMigration {
    private NewFrameCamouflageMigration() {}
    record Plan(List<CompoundTag> additions, List<String> errors) {
        void commit(CompoundTag chunk) {
            if (additions.isEmpty()) return;
            ListTag entities = chunk.getList("block_entities", Tag.TAG_COMPOUND).copy();
            additions.forEach(entities::add);
            chunk.put("block_entities", entities);
        }
    }
    static Plan prepare(CompoundTag chunk, CompiledMigrationSet set, CompatibilitySnapshot snapshot, int chunkX, int chunkZ) {
        List<CompoundTag> additions = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        Set<String> occupied = new HashSet<>();
        for (Tag raw : chunk.getList("block_entities", Tag.TAG_COMPOUND)) {
            CompoundTag entity = (CompoundTag)raw;
            occupied.add(entity.getInt("x") + "," + entity.getInt("y") + "," + entity.getInt("z"));
        }
        for (Tag raw : chunk.getList("sections", Tag.TAG_COMPOUND)) {
            CompoundTag section = (CompoundTag)raw;
            CompoundTag states = section.getCompound("block_states");
            ListTag palette = states.getList("palette", Tag.TAG_COMPOUND);
            Map<Integer, String[]> targets = new HashMap<>();
            for (int index = 0; index < palette.size(); index++) {
                BlockStateTag source = BlockStateTag.fromNbt(palette.getCompound(index));
                var rule = set.match(source.id(), source);
                if (rule == null || !rule.metadata().containsKey("camouflage_block")) continue;
                String camouflage = String.valueOf(rule.metadata().get("camouflage_block"));
                String targetEntity = snapshot.framedEntityByBlock().get(rule.targetId());
                if (targetEntity == null || !snapshot.framedEntityIds().contains(targetEntity) || !set.isModern(camouflage)) {
                    errors.add("Frame/camouflage target unavailable for " + source.id());
                    continue;
                }
                targets.put(index, new String[]{targetEntity, camouflage});
            }
            if (targets.isEmpty()) continue;
            long[] data;
            try { data = palette.size() > 1 ? PaletteRepacker.readData(states.get("data"), palette.size()) : new long[0]; }
            catch (RuntimeException ex) { errors.add("Malformed camouflage section: " + ex.getMessage()); continue; }
            int bits = Math.max(4, PaletteRepacker.widthFor(palette.size())), perLong = 64 / bits;
            for (int position = 0; position < 4096; position++) {
                int index = palette.size() == 1 ? 0 : (int)((data[position / perLong]
                        >>> ((position % perLong) * bits)) & ((1L << bits) - 1));
                String[] target = targets.get(index);
                if (target == null) continue;
                int x = chunkX * 16 + (position & 15);
                int z = chunkZ * 16 + ((position >>> 4) & 15);
                int y = section.getByte("Y") * 16 + (position >>> 8);
                String location = x + "," + y + "," + z;
                if (!occupied.add(location)) {
                    errors.add("Existing entity conflicts with new camouflage at " + location); continue;
                }
                CompoundTag entity = new CompoundTag();
                entity.putString("id", target[0]); entity.putInt("x", x); entity.putInt("y", y); entity.putInt("z", z);
                CompoundTag camo = new CompoundTag(); camo.putString("type", "framedblocks:block");
                camo.put("state", BlockStateTag.ofId(target[1]).toNbt());
                entity.put("camo", camo); entity.putByte("updated", (byte)0);
                additions.add(entity);
            }
        }
        return new Plan(List.copyOf(additions), List.copyOf(errors));
    }
}
