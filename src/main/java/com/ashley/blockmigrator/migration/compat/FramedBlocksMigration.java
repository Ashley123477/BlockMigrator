package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.migration.EncounterPolicy;
import com.ashley.blockmigrator.migration.EncounterReporter;
import com.ashley.blockmigrator.migration.MigrationAction;
import com.ashley.blockmigrator.migration.MigrationClass;
import com.ashley.blockmigrator.migration.compile.CompiledMigrationSet;
import com.ashley.blockmigrator.migration.palette.PaletteRepacker;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/** Converts 5.11.5 material NBT to 10.6.2 containers before block entities are decoded. */
public final class FramedBlocksMigration {
    private FramedBlocksMigration() {}

    /** Prepared changes are committed only after the palette pass accepts the chunk. */
    public record Plan(ListTag entities, int changedEntities, int changedSlots,
                       boolean aborted, List<String> warnings) {
        public boolean changed() { return changedEntities > 0; }
        public void commit(CompoundTag chunk) {
            if (changed() && !aborted) chunk.put("block_entities", entities);
        }
    }

    public static Plan prepare(CompoundTag chunk, CompiledMigrationSet set,
                               CompatibilitySnapshot snapshot, String dimension, int chunkX, int chunkZ) {
        List<String> warnings = new ArrayList<>();
        if (snapshot.framedEntityIds().isEmpty() || !chunk.contains("block_entities", Tag.TAG_LIST)) {
            return new Plan(null, 0, 0, false, List.of());
        }
        ListTag original = chunk.getList("block_entities", Tag.TAG_COMPOUND);
        ListTag replacements = null;
        int entities = 0;
        int slots = 0;
        for (int i = 0; i < original.size(); i++) {
            CompoundTag entity = original.getCompound(i);
            if (!entity.getString("id").startsWith("framedblocks:")
                    || (!entity.contains("camo_state") && !entity.contains("camo_state_two"))) continue;
            CompoundTag copy = entity.copy();
            int converted = 0;
            try {
                for (String suffix : List.of("", "_two")) {
                    String sourceKey = "camo_state" + suffix;
                    String targetKey = "camo" + suffix;
                    // Presence, not emptiness: a deliberately cleared modern camo wins.
                    if (copy.contains(targetKey) || !copy.contains(sourceKey)) continue;
                    if (!copy.contains(sourceKey, Tag.TAG_COMPOUND)
                            || !copy.getCompound(sourceKey).contains("Name", Tag.TAG_STRING)) {
                        warnings.add(location(entity) + ": malformed " + sourceKey);
                        continue;
                    }
                    BlockStateTag source = BlockStateTag.fromNbt(copy.getCompound(sourceKey));
                    BlockStateTag target = resolve(source, set, entity, dimension, chunkX, chunkZ);
                    if (target == null) {
                        warnings.add(location(entity) + ": unresolved material " + source.id());
                        continue;
                    }
                    CompoundTag camo = new CompoundTag();
                    if (target.id().equals("minecraft:air")) {
                        camo.putString("type", "framedblocks:empty");
                    } else if (snapshot.fluidByBlock().containsKey(target.id())) {
                        camo.putString("type", "framedblocks:fluid");
                        camo.putString("fluid", snapshot.fluidByBlock().get(target.id()));
                        camo.putString("flow_dir", "down");
                    } else {
                        camo.putString("type", "framedblocks:block");
                        camo.put("state", target.toNbt());
                    }
                    copy.put(targetKey, camo);
                    converted++;
                }
                if (converted == 0) continue;
                // Many double block entities were consolidated into framed_double_tile.
                // Select the unique current type accepting the actual block at this position.
                String blockId = blockAt(chunk, entity);
                // This preparation happens before the palette pass. Resolve direct block renames
                // before asking which current entity type accepts the block (e.g. gate_door -> gate).
                var blockState = blockStateAt(chunk, entity);
                var blockRule = blockState == null ? null : set.match(blockId, blockState);
                if (blockRule != null && blockRule.action() == MigrationAction.MIGRATE) {
                    blockId = blockRule.targetId();
                }
                String targetEntity = snapshot.framedEntityByBlock().get(blockId);
                if (targetEntity != null) copy.putString("id", targetEntity);
                if (!snapshot.framedEntityIds().contains(copy.getString("id"))) {
                    warnings.add(location(entity) + ": cannot resolve current block entity type");
                    continue;
                }
                // Force FramedBlocks to recalculate solidity/light with the recovered materials.
                copy.putByte("updated", (byte) 0);
                if (replacements == null) replacements = original.copy();
                replacements.set(i, copy);
                slots += converted;
                entities++;
            } catch (AbortMigration e) {
                return new Plan(null, 0, 0, true, List.copyOf(warnings));
            } catch (RuntimeException e) {
                warnings.add(location(entity) + ": conversion failed: " + e.getMessage());
            }
        }
        return new Plan(replacements, entities, slots, false, List.copyOf(warnings));
    }

    private static BlockStateTag resolve(BlockStateTag source, CompiledMigrationSet set,
                                         CompoundTag entity, String dimension, int chunkX, int chunkZ) {
        var rule = set.match(source.id(), source);
        if (rule != null && rule.action() == MigrationAction.MIGRATE) {
            return rule.transform().apply(source, rule.target(), null);
        }
        var legacy = set.legacyEntry(source.id());
        if (rule == null && legacy == null && set.isModern(source.id())) return source;
        EncounterPolicy policy = rule != null ? rule.policy()
                : legacy != null ? legacy.policy() : set.globalMissingPolicy();
        MigrationClass cls = rule != null ? rule.classification()
                : legacy != null ? legacy.classification() : MigrationClass.GLOBAL_MISSING;
        set.statistics().encounter(cls);
        if (cls == MigrationClass.GLOBAL_MISSING) set.statistics().framedMissingMaterialSlot();
        if (set.statistics().encounters() != null) {
            set.statistics().encounters().record(source.id(), cls, policy.name(),
                    rule != null ? rule.packId() : legacy != null ? legacy.packId() : null,
                    Map.of("source_kind", "framedblocks_material", "currently_registered", set.isModern(source.id())),
                    1, new EncounterReporter.ChunkSample(dimension, chunkX, chunkZ,
                            List.of(Math.floorDiv(entity.getInt("y"), 16)), 1), false);
        }
        if (policy == EncounterPolicy.ABORT_CHUNK) throw new AbortMigration();
        if (policy == EncounterPolicy.REPLACE_WITH_FALLBACK) {
            return rule != null || legacy != null ? set.fallbackTag() : set.globalMissingFallbackTag();
        }
        return null;
    }

    private static String location(CompoundTag entity) {
        return entity.getString("id") + " at " + entity.getInt("x") + "," + entity.getInt("y") + "," + entity.getInt("z");
    }

    static String blockAt(CompoundTag chunk, CompoundTag entity) {
        var state = blockStateAt(chunk, entity);
        return state == null ? "" : state.id();
    }

    static BlockStateTag blockStateAt(CompoundTag chunk, CompoundTag entity) {
        if (!entity.contains("x", Tag.TAG_INT) || !entity.contains("y", Tag.TAG_INT)
                || !entity.contains("z", Tag.TAG_INT)) return null;
        int y = entity.getInt("y");
        for (Tag tag : chunk.getList("sections", Tag.TAG_COMPOUND)) {
            CompoundTag section = (CompoundTag) tag;
            if (section.getByte("Y") != Math.floorDiv(y, 16)) continue;
            CompoundTag bs = section.getCompound("block_states");
            ListTag palette = bs.getList("palette", Tag.TAG_COMPOUND);
            if (palette.isEmpty()) return null;
            int index = 0;
            if (palette.size() > 1) {
                long[] data = PaletteRepacker.readData(bs.get("data"), palette.size());
                int position = ((y & 15) << 8) | ((entity.getInt("z") & 15) << 4) | (entity.getInt("x") & 15);
                int bits = PaletteRepacker.widthFor(palette.size());
                int perLong = 64 / bits;
                index = (int) ((data[position / perLong] >>> ((position % perLong) * bits)) & ((1L << bits) - 1));
            }
            return BlockStateTag.fromNbt(palette.getCompound(index));
        }
        return null;
    }

    private static final class AbortMigration extends RuntimeException {}
}
