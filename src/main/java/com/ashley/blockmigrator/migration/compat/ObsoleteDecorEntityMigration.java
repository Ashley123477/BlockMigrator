package com.ashley.blockmigrator.migration.compat;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.nbt.*;

/** Modern static decorations cannot store an old inventory. Recover its contents as durable native item entities. */
final class ObsoleteDecorEntityMigration {
    private ObsoleteDecorEntityMigration() {}
    static void validateStatic(CompoundTag source) {
        var allowed=java.util.Set.of("id","x","y","z","keepPacked","Items","ForgeCaps");
        if (!allowed.containsAll(source.getAllKeys()) || !source.getCompound("ForgeCaps").isEmpty())
            throw new IllegalArgumentException("Static decoration has additional saved data requiring a converter");
    }
    static int recover(CompoundTag chunk, CompoundTag source) {
        return recover(chunk,source,id -> BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(id)));
    }
    static int recover(CompoundTag chunk, CompoundTag source, Predicate<String> registered) {
        var wrapper=new CompoundTag(); var list=new ListTag(); list.add(source.copy()); wrapper.put("block_entities",list);
        var books=WrittenBookMigration.migrate(wrapper);
        if(!books.warnings().isEmpty())throw new IllegalArgumentException(books.warnings().toString());
        var copy=wrapper.getList("block_entities",10).getCompound(0);
        ApprovedItemMigration.migrate(copy, registered, id -> true);
        var recovered=new ListTag();
        int index=0;
        for (Tag raw : copy.getList("Items",10)) {
            var stack=(CompoundTag)raw;
            if(stack.isEmpty())continue;
            if(!stack.contains("count",Tag.TAG_ANY_NUMERIC) && !stack.contains("Count",Tag.TAG_ANY_NUMERIC))
                throw new IllegalArgumentException("Decoration inventory stack has no numeric count");
            var item=TradingPostMigration.item((CompoundTag)raw);
            if (item.isEmpty()) continue;
            if (!registered.test(item.getString("id"))) throw new IllegalArgumentException("Decoration inventory item needs a registered successor: "+item.getString("id"));
            item.remove("Slot");
            var drop=new CompoundTag(); drop.putString("id","minecraft:item");drop.put("Item",item);
            var position=new ListTag(); position.add(DoubleTag.valueOf(source.getInt("x")+.5));
            position.add(DoubleTag.valueOf(source.getInt("y")+.5));position.add(DoubleTag.valueOf(source.getInt("z")+.5));drop.put("Pos",position);
            var motion=new ListTag();for(int i=0;i<3;i++)motion.add(DoubleTag.valueOf(0));drop.put("Motion",motion);
            drop.putShort("Age",(short)-32768);drop.putShort("PickupDelay",(short)0);drop.putShort("Health",(short)5);
            drop.putUUID("UUID",UUID.nameUUIDFromBytes((source.getString("id")+":"+source.getInt("x")+","+source.getInt("y")+","+source.getInt("z")+":"+index++).getBytes(StandardCharsets.UTF_8)));
            recovered.add(drop);
        }
        // Stage every item first: an unavailable successor must not partially publish recovered stock.
        if (!recovered.isEmpty()) {
            var entities=chunk.getList("entities",10).copy();
            for(Tag raw:recovered) {
                var drop=(CompoundTag)raw;
                if(entities.stream().noneMatch(e -> e instanceof CompoundTag c && c.hasUUID("UUID") && c.getUUID("UUID").equals(drop.getUUID("UUID")))) entities.add(drop);
            }
            chunk.put("entities",entities);
        }
        return recovered.size();
    }
}
