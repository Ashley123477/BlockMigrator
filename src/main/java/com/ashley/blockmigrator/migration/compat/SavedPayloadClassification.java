package com.ashley.blockmigrator.migration.compat;

import net.minecraft.nbt.*;

/** Context matters: Moonlight fluid payloads use the same id/count keys as items. */
public final class SavedPayloadClassification {
    private SavedPayloadClassification() {}
    public static boolean isItem(CompoundTag tag, String field) {
        return !field.equals("fluid") && !field.equals("FluidHolder")
                && !field.equals("entity") && !field.equals("nbt") && !field.equals("Passengers")
                && tag.contains("id", Tag.TAG_STRING)
                && (tag.contains("Count", Tag.TAG_ANY_NUMERIC) || tag.contains("count", Tag.TAG_ANY_NUMERIC))
                && !(tag.contains("x") && tag.contains("y") && tag.contains("z"))
                && !tag.contains("Pos",Tag.TAG_LIST);
    }
    public static boolean archived(String field) { return field.startsWith("blockmigrator:legacy") || field.equals("crimeadditions:flashnpc"); }
}
