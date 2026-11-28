package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.migration.state.BlockStateTag;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Legacy Nifty facing-only states: posts and stop signs with newly added properties. */
public final class NiftyPostMigration {
    private static final Set<String> IDS = Set.of("nifty:sign_post_metal", "nifty:sign_post_wood");
    private static final Set<String> FACINGS = Set.of("north", "south", "east", "west");

    private NiftyPostMigration() {}

    public static BlockStateTag migrate(BlockStateTag state) {
        boolean sign = state.id().startsWith("nifty:") && state.id().endsWith("_sign");
        if (!IDS.contains(state.id()) && !sign) return state;
        CompoundTag tag = state.toNbt();
        CompoundTag props = tag.getCompound("Properties");
        // Requested repair also applies to already-upgraded signs. Keep every other state.
        if (sign) {
            props.putString("alt", "false");
            tag.put("Properties", props);
            return BlockStateTag.fromNbt(tag);
        }
        // Exact legacy signature observed in 1.25.2 and the original world. Modern posts
        // always have axis/waterlogged; never force those back to upright/dry on reload.
        if (props.size() != 1 || !props.contains("facing", Tag.TAG_STRING)
                || !FACINGS.contains(props.getString("facing"))) return state;
        props.remove("facing");
        props.putString("axis", "y");
        props.putString("waterlogged", "false");
        for (String side : Set.of("down", "up", "north", "south", "west", "east")) {
            props.putString("chain_" + side, "false");
        }
        return BlockStateTag.fromNbt(tag);
    }
}
