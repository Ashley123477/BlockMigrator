package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.migration.state.BlockStateTag;
import java.util.Map;
import java.util.Set;
import net.minecraft.nbt.StringTag;

/** Supplementaries 1.5.18 hanging signs -> vanilla 1.21.1 hanging signs. */
public final class SupplementariesSignMigration {
    private static final Set<String> WOODS = Set.of("oak", "spruce", "birch", "jungle", "acacia",
            "dark_oak", "mangrove", "cherry", "bamboo", "crimson", "warped");
    private SupplementariesSignMigration() {}

    public static boolean isLegacyId(String id) {
        return id.startsWith("supplementaries:hanging_sign_")
                || (id.startsWith("supplementaries:") && id.contains("/hanging_sign_"));
    }

    public static BlockStateTag migrate(BlockStateTag state) {
        if (!isLegacyId(state.id())) return state;
        String wood = state.id().substring(state.id().indexOf("hanging_sign_") + "hanging_sign_".length());
        if (!WOODS.contains(wood)) wood = wood.equals("skyroot") ? "birch" : "oak";
        var props = state.toNbt().getCompound("Properties");
        String axis = props.getString("axis");
        if (!axis.equals("x") && !axis.equals("z")) return state;
        String water = props.getString("waterlogged").equals("true") ? "true" : "false";
        if (props.getString("sign_attachment").equals("ceiling")) {
            return BlockStateTag.of("minecraft:" + wood + "_hanging_sign", Map.of(
                    "rotation", StringTag.valueOf(axis.equals("x") ? "0" : "4"),
                    "attached", StringTag.valueOf("false"), "waterlogged", StringTag.valueOf(water)));
        }
        if (props.getString("sign_attachment").isEmpty()) return state;
        return BlockStateTag.of("minecraft:" + wood + "_wall_hanging_sign", Map.of(
                "facing", StringTag.valueOf(axis.equals("x") ? "south" : "west"),
                "waterlogged", StringTag.valueOf(water)));
    }
}
