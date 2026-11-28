package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.BlockMigrator;
import com.ashley.blockmigrator.MigrationManager;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

/** Pre-decode item/vehicle compatibility for player files and standalone entity regions. */
public final class StandaloneMigration {
    private StandaloneMigration() {}
    static boolean retireCars() {
        var set=MigrationManager.INSTANCE.current();
        if(set==null)return false;
        var rule=set.match("car:guard_rail",BlockStateTag.ofId("car:guard_rail"));
        return rule!=null && "minecraft:air".equals(rule.targetId());
    }
    public static CompoundTag player(CompoundTag original) {
        if(!MigrationManager.INSTANCE.hasMigrationSet())return original;
        return items(original,retireCars());
    }
    static CompoundTag items(CompoundTag original,boolean removeCars) {
        // These entities are already normalized by the native target serializer. Their
        // permanent recovery record contains untouched 1.18 data and must stay untouched.
        if(original.getCompound("NeoForgeData").contains("crimeadditions:flashnpc"))return original.copy();
        CompoundTag copy=CreateContraptionMigration.migrate(original).copy();
        if(copy.getCompound("RootVehicle").getCompound("Entity").getString("id").startsWith("simpleplanes:"))copy.remove("RootVehicle");
        if(removeCars) {
            RetiredBlockEntityMigration.removeCarItems(copy,0);
            if(copy.getCompound("RootVehicle").getCompound("Entity").getString("id").startsWith("car:"))copy.remove("RootVehicle");
        }
        CompoundTag wrapper=new CompoundTag();ListTag roots=new ListTag();roots.add(copy);wrapper.put("block_entities",roots);
        var result=DelightfulItemMigration.migrate(wrapper);
        result.warnings().forEach(w->BlockMigrator.LOGGER.warn("[BlockMigrator] {}",w));
        var approved=ApprovedItemMigration.migrate(wrapper);
        InventoryItemStackMigration.migrate(wrapper);
        var etched=EtchedItemMigration.migrate(wrapper);
        etched.warnings().forEach(w->BlockMigrator.LOGGER.warn("[BlockMigrator] {}",w));
        EmptyItemStackMigration.migrate(wrapper);
        approved.warnings().forEach(w->BlockMigrator.LOGGER.warn("[BlockMigrator] {}",w));
        return wrapper.getList("block_entities",10).getCompound(0);
    }
    public static ListTag entities(ListTag original) {
        if(!MigrationManager.INSTANCE.hasMigrationSet())return original;
        return entities(original,retireCars());
    }
    static ListTag entities(ListTag original,boolean removeCars) {
        return entities(original,removeCars,id->net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.containsKey(net.minecraft.resources.ResourceLocation.parse(id)));
    }
    static ListTag entities(ListTag original,boolean removeCars,java.util.function.Predicate<String> registered) {
        ListTag kept=new ListTag();
        for(int i=0;i<original.size();i++) {
            CompoundTag entity=original.getCompound(i);
            if((removeCars && entity.getString("id").startsWith("car:")) || entity.getString("id").startsWith("simpleplanes:")
                    || entity.getString("id").startsWith("cgm:") || entity.getString("id").startsWith("additionalguns:")) {
                // Preserve non-Car passengers instead of deleting them with their vehicle.
                kept.addAll(entities(entity.getList("Passengers",10),removeCars,registered));
                continue;
            }
            CompoundTag copy=items(entity,removeCars);
            if(entity.getString("id").equals("minecraft:item")
                    && ApprovedItemMigration.removed(entity.getCompound("Item").getString("id"))) {
                kept.addAll(entities(copy.getList("Passengers",10),removeCars,registered));
                continue;
            }
            if(copy.getString("id").equals("decorative_blocks:dummy") && registered.test("decorative_blocks:dummy_entity"))
                copy.putString("id","decorative_blocks:dummy_entity");
            if(copy.getString("id").equals("tconstruct:fancy_item_frame")) {
                if(registered.test("quark:glass_frame")) {
                    copy.putString("id","quark:glass_frame");
                    copy.putBoolean("isShiny",false);
                    if(copy.contains("Item",10))copy.put("Item",TradingPostMigration.item(copy.getCompound("Item")));
                } else BlockMigrator.LOGGER.warn("[BlockMigrator] Quark glass frame entity unavailable; retained legacy fancy frame");
            }
            if(copy.contains("Passengers",9))copy.put("Passengers",entities(copy.getList("Passengers",10),removeCars,registered));
            kept.add(copy);
        }
        return kept;
    }
}
