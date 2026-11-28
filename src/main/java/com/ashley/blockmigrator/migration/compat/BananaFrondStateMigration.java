package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.migration.state.BlockStateTag;
import java.util.Set;
import net.minecraft.nbt.Tag;

/** The old unsized frond is medium, while the new default is small. */
public final class BananaFrondStateMigration {
    private static final Set<String> FACINGS = Set.of("up", "down", "north", "south", "east", "west");

    private BananaFrondStateMigration() {}

    public static BlockStateTag migrate(BlockStateTag state) {
        if (!state.id().equals("neapolitan:banana_frond")) return state;
        var nbt = state.toNbt();
        var properties = nbt.getCompound("Properties");
        // Current saved states always carry size/moist. Only consume the exact old signature.
        if (properties.size() != 1 || !properties.contains("facing", Tag.TAG_STRING)
                || !FACINGS.contains(properties.getString("facing"))) return state;
        properties.putString("size", "2");
        properties.putString("moist", "false");
        return BlockStateTag.fromNbt(nbt);
    }
}
