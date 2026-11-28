package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.BlockMigrator;
import com.ashley.blockmigrator.MigrationManager;
import com.ashley.blockmigrator.migration.compile.CompiledMigrationSet;
import net.minecraft.nbt.*;

/** Plot reset templates use vanilla structure palettes rather than chunk sections. */
public final class StructureTemplateMigration {
    private StructureTemplateMigration() {}
    public static CompoundTag migrate(CompoundTag source) {
        var set=MigrationManager.INSTANCE.current();
        if(set==null || !source.contains("palette",9))return source;
        try {return convert(source,set,set.compatibility());}
        catch(RuntimeException failure) {
            BlockMigrator.LOGGER.error("[BlockMigrator] Structure template conversion failed; input retained: {}",failure.toString());return source;
        }
    }
    static CompoundTag convert(CompoundTag source,CompiledMigrationSet set,CompatibilitySnapshot snapshot) {
        var captured=new CompoundTag();captured.putString("Type","blockmigrator:structure_template");
        var blocks=new CompoundTag();blocks.put("Palette",source.getList("palette",10).copy());var records=new ListTag();
        for(Tag raw:source.getList("blocks",10)) {
            var block=((CompoundTag)raw).copy();block.putInt("State",block.getInt("state"));
            if(block.contains("nbt",10))block.put("Data",block.getCompound("nbt").copy());records.add(block);
        }
        blocks.put("BlockList",records);captured.put("Blocks",blocks);
        var converted=CreateContraptionMigration.contraption(captured,set,snapshot).getCompound("Blocks");
        var result=source.copy();result.put("palette",converted.getList("Palette",10));
        var output=new ListTag();
        for(Tag raw:converted.getList("BlockList",10)) {
            var block=(CompoundTag)raw;block.putInt("state",block.getInt("State"));block.remove("State");
            if(block.contains("Data",10))block.put("nbt",block.getCompound("Data"));else block.remove("nbt");block.remove("Data");output.add(block);
        }
        result.put("blocks",output);return result;
    }
    public static CompoundTag convertStrict(CompoundTag source,CompiledMigrationSet set) {
        if(!source.contains("palette",Tag.TAG_LIST)||source.contains("palettes"))throw new IllegalArgumentException("Unsupported template palette schema");
        var result=convert(source,set,set.compatibility());
        if(source.contains("entities") && !source.contains("entities",Tag.TAG_LIST))throw new IllegalArgumentException("Invalid template entities schema");
        if(source.get("entities") instanceof ListTag list && !list.isEmpty() && list.getElementType()!=Tag.TAG_COMPOUND)
            throw new IllegalArgumentException("Invalid template entity record type");
        result.put("entities",TemplateEntityMigration.convert(source.getList("entities",Tag.TAG_COMPOUND),set));
        for(Tag raw:result.getList("palette",Tag.TAG_COMPOUND)) {
            String id=((CompoundTag)raw).getString("Name");
            if(!set.isModern(id))throw new IllegalArgumentException("Unregistered template block "+id);
        }
        for(Tag raw:result.getList("blocks",Tag.TAG_COMPOUND)) {
            var block=(CompoundTag)raw;
            if(block.contains("nbt",Tag.TAG_COMPOUND)) {
                String id=block.getCompound("nbt").getString("id");
                if(!set.compatibility().entityIds().contains(id))throw new IllegalArgumentException("Unregistered template block entity "+id);
                var entity=block.getCompound("nbt");
                if(id.startsWith("framedblocks:"))for(String suffix:java.util.List.of("","_two")) {
                    if(entity.contains("camo_state"+suffix) && !entity.contains("camo"+suffix))throw new IllegalArgumentException("Unconverted FramedBlocks material in "+id);
                }
            }
        }
        validateItems(result,"");
        return result;
    }
    private static void validateItems(Tag raw,String field) {
        if(raw instanceof CompoundTag tag) {
            if(SavedPayloadClassification.isItem(tag,field)) {
                var id=net.minecraft.resources.ResourceLocation.tryParse(tag.getString("id"));
                if(id==null||!net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(id))throw new IllegalArgumentException("Unregistered template item "+tag.getString("id"));
            }
            for(String key:tag.getAllKeys())if(!SavedPayloadClassification.archived(key))validateItems(tag.get(key),key);
        }else if(raw instanceof ListTag list)for(Tag tag:list)validateItems(tag,field);
    }
}
