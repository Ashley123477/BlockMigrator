package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.migration.state.BlockStateTag;

public final class CreateDecoMigration {
    private CreateDecoMigration() {}
    public static BlockStateTag orientPlacard(BlockStateTag source, BlockStateTag target) {
        if (!source.id().startsWith("createdeco:") || !source.id().endsWith("_decal")
                || !target.id().startsWith("createdeco:") || !target.id().endsWith("_placard")) return target;
        var tag = target.toNbt();
        var props = tag.getCompound("Properties");
        String facing = source.toNbt().getCompound("Properties").getString("facing");
        String opposite = switch (facing) {
            case "north" -> "south"; case "south" -> "north";
            case "east" -> "west"; case "west" -> "east"; default -> "";
        };
        if (opposite.isEmpty()) return target;
        props.putString("facing", opposite);
        props.putString("face", "wall");
        tag.put("Properties", props);
        return BlockStateTag.fromNbt(tag);
    }
}
