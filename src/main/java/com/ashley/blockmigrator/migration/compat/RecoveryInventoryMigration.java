package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.migration.MigrationAction;
import com.ashley.blockmigrator.migration.compile.CompiledMigrationSet;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import java.util.Map;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/** Inventory formats verified against the supplied CalemiCrime, CFM and Alcocraft jars. */
final class RecoveryInventoryMigration {
    private RecoveryInventoryMigration() {}

    private static final Set<String> KEG_ITEMS = Set.of("hop", "hop_seeds", "dry_seeds", "mug",
            "keg", "sun_pale_ale", "digger_bitter", "nether_porter", "wither_stout", "magnet_pilsner",
            "drowned_ale", "night_rauch", "ice_beer", "kvass", "leprechaun_cider", "chorus_ale", "nether_star_lager");

    static void keg(CompoundTag entity, CompiledMigrationSet set) {
        if (!entity.contains("Items") && entity.contains("inventory", Tag.TAG_COMPOUND)) {
            entity.put("Items", entity.getCompound("inventory").getList("Items", Tag.TAG_COMPOUND).copy());
        }
        copyField(entity, "water", "waterLevel");
        copyField(entity, "beer", "beerLevel");
        copyField(entity, "gem_cutting_station.progress", "progress");
        // Both supplied jars use beer types 1..12 and four ingredient slots, with identical fluid units.
        inventory(entity, set, true);
    }

    private static void copyField(CompoundTag entity, String old, String modern) {
        if (!entity.contains(modern) && entity.contains(old)) entity.put(modern, entity.get(old).copy());
    }

    static void inventory(CompoundTag entity, CompiledMigrationSet set, boolean keg) {
        if (!entity.contains("Items", Tag.TAG_LIST)) return;
        ListTag items = new ListTag();
        for (Tag raw : entity.getList("Items", Tag.TAG_COMPOUND)) {
            CompoundTag source = (CompoundTag) raw;
            CompoundTag item = source.copy();
            String id = item.getString("id");
            // Approved only for mine-generator refill stacks, never ordinary storage or palettes.
            if ((entity.getString("id").equals("calemicrime:mine_generator") || entity.getString("id").equals("cplots:mine_generator")) && id.startsWith("tconstruct:")) {
                item.putString("id", "minecraft:stone");
            }
            // Use the same compiled mapping as the palette. Disabled packs cannot silently affect generators.
            if (set != null && (id.startsWith("thermal:") || id.startsWith("biggerreactors:")
                    || id.startsWith("calemieconomy:") || id.startsWith("ae2:")) && id.contains("ore")) {
                var rule = set.match(id, BlockStateTag.of(id, Map.of()));
                if (rule != null && rule.action() == MigrationAction.MIGRATE && !rule.isConditional()) {
                    item.putString("id", rule.targetId());
                }
            }
            if (keg && id.startsWith("alcocraft:")) {
                String path = id.substring("alcocraft:".length());
                if (path.equals("spruce_keg")) path = "keg";
                else if (path.equals("spruce_mug")) path = "mug";
                else if (path.startsWith("spruce_mug_")) path = path.substring("spruce_mug_".length());
                if (KEG_ITEMS.contains(path)) item.putString("id", "alcocraftplus:" + path);
            }
            item = TradingPostMigration.item(item);
            if (item.isEmpty()) continue;
            if (source.contains("Slot")) item.putByte("Slot", (byte) source.getInt("Slot"));
            items.add(item);
        }
        entity.put("Items", items);
    }
}
