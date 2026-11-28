package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.migration.MigrationAction;
import com.ashley.blockmigrator.migration.compile.CompiledMigrationSet;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import java.util.*;
import net.minecraft.nbt.*;

/** Prepare native Amendments legacy Lantern NBT before any palette mutation. */
final class WallLanternMigration {
    private WallLanternMigration() {}
    record Plan(Map<Integer, CompoundTag> replacements, List<String> errors) {
        void commit(CompoundTag chunk) {
            if (replacements.isEmpty()) return;
            ListTag entities = chunk.getList("block_entities", Tag.TAG_COMPOUND).copy();
            replacements.forEach(entities::set);
            chunk.put("block_entities", entities);
        }
    }
    static Plan prepare(CompoundTag chunk, CompiledMigrationSet set, CompatibilitySnapshot snapshot) {
        Map<Integer, CompoundTag> replacements = new HashMap<>();
        List<String> errors = new ArrayList<>();
        var outer = set.match("supplementaries:wall_lantern", BlockStateTag.ofId("supplementaries:wall_lantern"));
        if (outer == null || !"amendments:wall_lantern".equals(outer.targetId())) return new Plan(Map.of(), List.of());
        ListTag entities = chunk.getList("block_entities", Tag.TAG_COMPOUND);
        for (int i = 0; i < entities.size(); i++) {
            CompoundTag entity = entities.getCompound(i);
            if (!entity.getString("id").equals("supplementaries:wall_lantern")) continue;
            String position = entity.getInt("x") + "," + entity.getInt("y") + "," + entity.getInt("z");
            try {
                if (!FramedBlocksMigration.blockAt(chunk, entity).equals("supplementaries:wall_lantern"))
                    throw new IllegalArgumentException("entity/palette mismatch");
                String targetEntity = snapshot.entityByBlock().get("amendments:wall_lantern");
                if (targetEntity == null) throw new IllegalArgumentException("target wall entity unavailable");
                if (!entity.contains("Lantern", Tag.TAG_COMPOUND)
                        || !entity.getCompound("Lantern").contains("Name", Tag.TAG_STRING))
                    throw new IllegalArgumentException("missing saved lantern variant");
                BlockStateTag held = BlockStateTag.fromNbt(entity.getCompound("Lantern"));
                var rule = set.match(held.id(), held);
                if (rule != null && rule.action() == MigrationAction.MIGRATE)
                    held = rule.transform().apply(held, rule.target(), null);
                if (!snapshot.wallLanternByLantern().containsKey(held.id()))
                    throw new IllegalArgumentException("no registered wall variant for " + held.id());
                if (entity.getBoolean("IsRedstone"))
                    throw new IllegalArgumentException("legacy redstone behavior needs separate validation");
                CompoundTag copy = entity.copy();
                copy.putString("id", targetEntity);
                copy.put("Lantern", held.toNbt());
                // Amendments 2.1.10 loadAdditional/setLevel natively resolves this saved
                // variant, retaining facing/attachment/waterlogged and the light state.
                replacements.put(i, copy);
            } catch (IllegalArgumentException ex) {
                errors.add("Wall lantern at " + position + ": " + ex.getMessage());
            }
        }
        return new Plan(Map.copyOf(replacements), List.copyOf(errors));
    }
}
