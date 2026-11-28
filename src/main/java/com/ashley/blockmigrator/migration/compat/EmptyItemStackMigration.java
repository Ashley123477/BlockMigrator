package com.ashley.blockmigrator.migration.compat;

import java.util.List;
import java.util.Set;
import net.minecraft.nbt.*;

/** Old explicit air/zero stacks must use the modern optional empty representation. */
final class EmptyItemStackMigration {
    private EmptyItemStackMigration() {}
    static boolean empty(CompoundTag tag) {
        if (!tag.contains("id", Tag.TAG_STRING)) return false;
        if (tag.getString("id").equals("minecraft:air")) return true;
        var id = net.minecraft.resources.ResourceLocation.tryParse(tag.getString("id"));
        // Modern soft-fluid stacks also have id/count. Never clear those as item stacks.
        return tag.contains("count", Tag.TAG_ANY_NUMERIC) && tag.getInt("count") <= 0
                    && id != null && net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(id)
                || !tag.contains("count") && tag.contains("Count", Tag.TAG_ANY_NUMERIC) && tag.getInt("Count") <= 0;
    }
    static int migrate(Tag tag) { return visit(tag, 0); }
    private static int visit(Tag tag, int depth) {
        if (depth > 64) return 0;
        int changed = 0;
        if (tag instanceof CompoundTag c) {
            if (empty(c)) {
                for (String key : List.copyOf(c.getAllKeys())) c.remove(key);
                return 1;
            }
            for (String key : List.copyOf(c.getAllKeys())) {
                if (SavedPayloadClassification.archived(key)) continue;
                Tag value = c.get(key);
                if (value instanceof ListTag list) {
                    boolean fixed = Set.of("HandItems", "ArmorItems", "Compartments").contains(key);
                    for (int i = list.size() - 1; i >= 0; i--) {
                        Tag child = list.get(i);
                        if (child instanceof CompoundTag item && (empty(item)
                                || item.contains("slot", Tag.TAG_ANY_NUMERIC) && empty(item.getCompound("item")))) {
                            if (fixed) list.set(i, new CompoundTag()); else list.remove(i);
                            changed++;
                        } else changed += visit(child, depth + 1);
                    }
                } else changed += visit(value, depth + 1);
            }
        } else if (tag instanceof ListTag list) for (Tag child : list) changed += visit(child, depth + 1);
        return changed;
    }
}
