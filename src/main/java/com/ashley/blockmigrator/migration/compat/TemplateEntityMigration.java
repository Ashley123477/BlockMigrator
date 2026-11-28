package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.migration.compile.CompiledMigrationSet;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import com.ashley.blockmigrator.migration.MigrationAction;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import java.util.function.Predicate;

/** Strict, copy-on-success template entity conversion. Unknown entities and cargo remain blockers. */
final class TemplateEntityMigration {
    private TemplateEntityMigration() {}
    static ListTag convert(ListTag source,CompiledMigrationSet set) {
        return convert(source,set,id->BuiltInRegistries.ENTITY_TYPE.containsKey(ResourceLocation.parse(id)),
                id->BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(id)));
    }
    static ListTag convert(ListTag source,CompiledMigrationSet set,Predicate<String> entities,Predicate<String> items) {
        var result=new ListTag();
        for(Tag raw:source) {
            if(!(raw instanceof CompoundTag record)||!record.contains("nbt",Tag.TAG_COMPOUND))
                throw new IllegalArgumentException("Template entity lacks compound payload");
            var copy=record.copy();
            var pos=copy.getList("pos",Tag.TAG_DOUBLE);var blockPos=copy.getList("blockPos",Tag.TAG_INT);
            if(pos.size()!=3||blockPos.size()!=3)throw new IllegalArgumentException("Template entity requires three position coordinates");
            for(int i=0;i<3;i++)if(!Double.isFinite(pos.getDouble(i)))throw new IllegalArgumentException("Nonfinite template entity position");
            var entity=copy.getCompound("nbt");
            if(entity.getString("id").equals("minecraft:item")&&java.util.Set.of("pipez:improved_upgrade","pipez:advanced_upgrade").contains(entity.getCompound("Item").getString("id"))) {
                if(!entity.getList("Passengers",Tag.TAG_COMPOUND).isEmpty())throw new IllegalArgumentException("Retired Pipez drop has passengers requiring preservation");
                // Explicit user retirement of this obsolete dropped upgrade; pipes are unaffected.
                continue;
            }
            payload(copy.getCompound("nbt"),set,entities,items,0);
            result.add(copy);
        }
        return result;
    }
    private static void payload(CompoundTag entity,CompiledMigrationSet set,Predicate<String> entities,Predicate<String> items,int depth) {
        if(depth>64)throw new IllegalArgumentException("Template entity nesting exceeds 64");
        String id=entity.getString("id");
        if(id.equals("decorative_blocks:dummy") && entities.test("decorative_blocks:dummy_entity")) {
            id="decorative_blocks:dummy_entity";entity.putString("id",id);
        }
        if(ResourceLocation.tryParse(id)==null||!entities.test(id))throw new IllegalArgumentException("Unsupported template entity "+id);
        // Preserve identity, custom fields, coordinates and every passenger. No retirement/removal path here.
        if(entity.contains("Passengers") && (!(entity.get("Passengers") instanceof ListTag list)
                || !list.isEmpty() && list.getElementType()!=Tag.TAG_COMPOUND))
            throw new IllegalArgumentException("Unsupported passenger payload");
        var passengers=entity.getList("Passengers",Tag.TAG_COMPOUND);
        for(Tag raw:passengers)payload((CompoundTag)raw,set,entities,items,depth+1);
        guardCargo(entity,0,"entity");
        stacks(entity,set,items,0,"entity");
    }
    private static void guardCargo(Tag raw,int depth,String field) {
        if(depth>128)throw new IllegalArgumentException("Template item nesting exceeds 128");
        if(raw instanceof CompoundTag tag) {
            if(SavedPayloadClassification.isItem(tag,field) && ApprovedItemMigration.removed(tag.getString("id")))
                throw new IllegalArgumentException("Preserved template item needs a successor: "+tag.getString("id"));
            for(String key:tag.getAllKeys())if(!SavedPayloadClassification.archived(key))guardCargo(tag.get(key),depth+1,key);
        } else if(raw instanceof ListTag list)for(Tag child:list)guardCargo(child,depth+1,field);
    }
    private static void stacks(Tag raw,CompiledMigrationSet set,Predicate<String> registered,int depth,String field) {
        if(depth>128)throw new IllegalArgumentException("Template item nesting exceeds 128");
        if(raw instanceof CompoundTag tag) {
            if(SavedPayloadClassification.isItem(tag,field)) {
                String id=tag.getString("id");
                if(ApprovedItemMigration.removed(id))throw new IllegalArgumentException("Preserved template item needs a successor: "+id);
                // Apply approved item aliases and component modernization without allowing deletions.
                ApprovedItemMigration.migrate(tag,registered,id2->BuiltInRegistries.DATA_COMPONENT_TYPE.containsKey(ResourceLocation.parse(id2)));
                id=tag.getString("id");
                if(!registered.test(id)&&set!=null) {
                    var rule=set.match(id,BlockStateTag.ofId(id));
                    if(rule!=null&&rule.action()==MigrationAction.MIGRATE&&!rule.isConditional()&&rule.targetId()!=null&&registered.test(rule.targetId()))
                        tag.putString("id",rule.targetId());
                }
                var converted=TradingPostMigration.item(tag);
                if(!converted.isEmpty()&&!registered.test(converted.getString("id")))throw new IllegalArgumentException("Unsupported template item "+converted.getString("id"));
                for(String key:java.util.List.copyOf(tag.getAllKeys()))tag.remove(key);
                for(String key:converted.getAllKeys())tag.put(key,converted.get(key));
            }
            for(String key:java.util.List.copyOf(tag.getAllKeys()))if(!SavedPayloadClassification.archived(key))stacks(tag.get(key),set,registered,depth+1,key);
        } else if(raw instanceof ListTag list)for(Tag child:list)stacks(child,set,registered,depth+1,field);
    }
}
