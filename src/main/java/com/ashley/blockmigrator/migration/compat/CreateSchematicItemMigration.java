package com.ashley.blockmigrator.migration.compat;

import java.util.Locale;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Repairs obsolete serialized component values without changing schematic file references. */
final class CreateSchematicItemMigration {
    private CreateSchematicItemMigration() {}
    static boolean fix(CompoundTag item) {
        if (!item.getString("id").startsWith("create:") || !item.contains("components", Tag.TAG_COMPOUND)) return false;
        var components = item.getCompound("components");
        var before = components.copy();
        for (String key : Set.of("create:schematic_anchor", "create:schematic_bounds")) {
            if (!components.contains(key, Tag.TAG_COMPOUND)) continue;
            var position = components.getCompound(key);
            if (position.getAllKeys().equals(Set.of("X", "Y", "Z"))
                    && position.contains("X", Tag.TAG_INT) && position.contains("Y", Tag.TAG_INT) && position.contains("Z", Tag.TAG_INT))
                components.putIntArray(key, new int[]{position.getInt("X"), position.getInt("Y"), position.getInt("Z")});
        }
        normalize(components, "create:schematic_rotation", Set.of("NONE", "CLOCKWISE_90", "CLOCKWISE_180", "COUNTERCLOCKWISE_90"));
        normalize(components, "create:schematic_mirror", Set.of("NONE", "LEFT_RIGHT", "FRONT_BACK"));
        return !before.equals(components);
    }
    private static void normalize(CompoundTag data, String key, Set<String> supported) {
        if (!data.contains(key, Tag.TAG_STRING)) return;
        String name=data.getString(key).toUpperCase(Locale.ROOT);
        if(supported.contains(name))data.putString(key,key.equals("create:schematic_rotation")
            ? net.minecraft.world.level.block.Rotation.valueOf(name).getSerializedName()
            : net.minecraft.world.level.block.Mirror.valueOf(name).getSerializedName());
    }
}
