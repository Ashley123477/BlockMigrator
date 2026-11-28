package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.BlockMigrator;
import com.ashley.blockmigrator.MigrationManager;
import com.ashley.blockmigrator.migration.MigrationStatistics;
import com.ashley.blockmigrator.migration.EncounterReporter;
import com.ashley.blockmigrator.migration.compile.CompiledMigrationSet;
import net.minecraft.nbt.*;

/** Converts assembled structures before Create decodes their private block palettes. */
public final class CreateContraptionMigration {
    private CreateContraptionMigration() {}

    public static CompoundTag migrate(CompoundTag original) {
        var set=MigrationManager.INSTANCE.current();
        if(set==null || !containsContraption(original,0))return original;
        try {return tree(original,set,set.compatibility());}
        catch(RuntimeException failure) {
            BlockMigrator.LOGGER.error("[BlockMigrator] Create contraption conversion failed; input retained: {}",failure.toString());
            return original;
        }
    }

    private static boolean containsContraption(Tag raw,int depth) {
        if(depth>128)return false;
        if(raw instanceof CompoundTag tag) {
            if(tag.contains("Type",8)&&tag.contains("Blocks"))return true;
            for(String key:tag.getAllKeys())if(!SavedPayloadClassification.archived(key)&&containsContraption(tag.get(key),depth+1))return true;
        } else if(raw instanceof ListTag list)for(Tag child:list)if(containsContraption(child,depth+1))return true;
        return false;
    }

    static CompoundTag tree(CompoundTag original,CompiledMigrationSet set,CompatibilitySnapshot snapshot) {
        var copy=original.copy();walk(copy,set,snapshot,0);return copy;
    }

    private static void walk(Tag raw,CompiledMigrationSet set,CompatibilitySnapshot snapshot,int depth) {
        if(depth>128)throw new IllegalArgumentException("Create data nesting exceeds 128");
        if(raw instanceof CompoundTag tag) {
            if(tag.contains("Type",Tag.TAG_STRING) && tag.contains("Blocks")) {
                var converted=contraption(tag,set,snapshot);
                for(String key:converted.getAllKeys())tag.put(key,converted.get(key));
            }
            for(String key:java.util.List.copyOf(tag.getAllKeys())) {
                if(SavedPayloadClassification.archived(key))continue;
                Tag child=tag.get(key);
                if(child instanceof CompoundTag || child instanceof ListTag)walk(child,set,snapshot,depth+1);
            }
        } else if(raw instanceof ListTag list)for(Tag child:list)walk(child,set,snapshot,depth+1);
    }

    static CompoundTag contraption(CompoundTag original,CompiledMigrationSet set,CompatibilitySnapshot snapshot) {
        var copy=original.copy();
        Tag blocks=copy.get("Blocks");
        boolean paletted=blocks instanceof CompoundTag;
        if(!paletted && !(blocks instanceof ListTag))throw new IllegalArgumentException("Unsupported Create Blocks schema");
        CompoundTag container=paletted?(CompoundTag)blocks:null;
        if(paletted && (!container.contains("Palette",9)||!container.contains("BlockList",9)))
            throw new IllegalArgumentException("Incomplete Create palette schema");
        ListTag sourcePalette=paletted?container.getList("Palette",10):null;
        ListTag records=paletted?container.getList("BlockList",10):(ListTag)blocks;
        ListTag palette=new ListTag();
        var indices=new java.util.HashMap<CompoundTag,Integer>();
        var stats=new MigrationStatistics();var encounters=new EncounterReporter(0);
        // Each captured block is run through the existing chunk + block-entity adapters.
        // The temporary section contains one state; no actual world chunk is read or written.
        for(int i=0;i<records.size();i++) {
            CompoundTag record=records.getCompound(i);
            CompoundTag state;
            if(paletted) {
                int index=record.getInt("State");
                if(index<0||index>=sourcePalette.size())throw new IllegalArgumentException("Invalid Create palette index "+index);
                state=sourcePalette.getCompound(index);
            } else {
                if(!record.contains("State",10))throw new IllegalArgumentException("Missing legacy Create block state");
                state=record.getCompound("State");
            }
            var primary=block(state,record.contains("Data",10)?record.getCompound("Data"):null,set,snapshot,stats,encounters);
            if(primary.data()!=null)record.put("Data",primary.data());else record.remove("Data");
            if(record.contains("UpdateTag",10)) {
                var update=record.getCompound("UpdateTag").copy();
                if(!update.contains("id") && primary.data()!=null)update.putString("id",primary.data().getString("id"));
                var converted=block(state,update,set,snapshot,stats,encounters);
                if(converted.data()!=null)record.put("UpdateTag",converted.data());else record.remove("UpdateTag");
            }
            if(paletted) {
                var next=primary.state();Integer index=indices.get(next);
                if(index==null){index=palette.size();palette.add(next);indices.put(next,index);}
                record.putInt("State",index);
            } else record.put("State",primary.state());
        }
        if(paletted)container.put("Palette",palette);
        return copy;
    }

    private record CapturedBlock(CompoundTag state,CompoundTag data) {}
    private static CapturedBlock block(CompoundTag state,CompoundTag data,CompiledMigrationSet set,CompatibilitySnapshot snapshot,
            MigrationStatistics stats,EncounterReporter encounters) {
        var chunk=new CompoundTag();var sections=new ListTag();var section=new CompoundTag();
        section.putByte("Y",(byte)0);var states=new CompoundTag();var palette=new ListTag();palette.add(state.copy());
        // A captured record is ONE block. A one-state section falsely represents 4,096
        // copies and makes NewFrameCamouflageMigration fabricate thousands of entities.
        palette.clear();var air=new CompoundTag();air.putString("Name","minecraft:air");
        palette.add(air);palette.add(state.copy());long[] cells=new long[256];cells[0]=1;
        states.put("palette",palette);states.putLongArray("data",cells);
        section.put("block_states",states);sections.add(section);chunk.put("sections",sections);
        var entities=new ListTag();
        if(data!=null) {
            var entity=data.copy();entity.putInt("x",0);entity.putInt("y",0);entity.putInt("z",0);entities.add(entity);
        }
        chunk.put("block_entities",entities);
        var outcome=ChunkMigration.migrateChunk("blockmigrator:create_contraption",0,0,chunk,set,
                stats,encounters,null,false,snapshot);
        if(outcome.aborted()||outcome.malformedSections()>0)throw new IllegalArgumentException("Captured block migration rejected: "+outcome.errors());
        if(!chunk.getList("entities",10).isEmpty())throw new IllegalArgumentException("Captured decoration contains inventory requiring recovery before assembly");
        outcome.errors().forEach(w->BlockMigrator.LOGGER.warn("[BlockMigrator] Create captured block {}: {}",state.getString("Name"),w));
        var migratedStates=chunk.getList("sections",10).getCompound(0).getCompound("block_states");
        var migratedPalette=migratedStates.getList("palette",10);
        var cellData=com.ashley.blockmigrator.migration.palette.PaletteRepacker.readData(migratedStates.get("data"),migratedPalette.size());
        int bits=Math.max(4,com.ashley.blockmigrator.migration.palette.PaletteRepacker.widthFor(migratedPalette.size()));
        int cellIndex=migratedPalette.size()==1?0:(int)(cellData[0]&((1L<<bits)-1));
        CompoundTag next=migratedPalette.getCompound(cellIndex);
        ListTag converted=chunk.getList("block_entities",10);
        if(converted.size()>1)throw new IllegalArgumentException("Captured block requires multiple block entities");
        CompoundTag saved=converted.isEmpty()?null:converted.getCompound(0);
        if(saved!=null)for(String axis:java.util.List.of("x","y","z")) {
            if(data!=null && data.contains(axis))saved.put(axis,data.get(axis).copy());else saved.remove(axis);
        }
        return new CapturedBlock(next,saved);
    }
}
