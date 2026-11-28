package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.migration.state.BlockStateTag;
import java.util.Set;

/** Current open doors contain only their top: legacy invisible lower sections must become air. */
public final class GarageDoorStateMigration {
    private static final Set<String> IDS=Set.of("mcwdoors:garage_white_door","mcwdoors:garage_silver_door","mcwdoors:garage_gray_door","mcwdoors:garage_black_door","mcwdoors:iron_portcullis","mcwdoors:wooden_portcullis");
    private GarageDoorStateMigration() {}
    public static BlockStateTag migrate(BlockStateTag state) {
        if(!IDS.contains(state.id()))return state;
        String part=state.propertyValue("part");
        if("true".equals(state.propertyValue("open"))&&("bottom".equals(part)||"middle".equals(part)))
            return BlockStateTag.of("minecraft:air",java.util.Map.of());
        if(!"bottom".equals(part))return state;
        var nbt=state.toNbt();nbt.getCompound("Properties").putString("part","middle");return BlockStateTag.fromNbt(nbt);
    }
}
