package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.migration.EncounterReporter;
import com.ashley.blockmigrator.migration.MigrationStatistics;
import com.ashley.blockmigrator.migration.compile.CompiledMigrationSet;
import com.ashley.blockmigrator.migration.palette.PaletteMigrator;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Coordinates palette and block-entity changes, honoring whole-chunk aborts in either pass. */
public final class ChunkMigration {
    private ChunkMigration() {}

    public static PaletteMigrator.ChunkOutcome migrateChunk(String dimension, int x, int z,
            CompoundTag chunk, CompiledMigrationSet set, MigrationStatistics stats,
            EncounterReporter encounters, BlockStateTag fallback, boolean verbose) {
        return migrateChunk(dimension, x, z, chunk, set, stats, encounters, fallback, verbose, set.compatibility());
    }

    static PaletteMigrator.ChunkOutcome migrateChunk(String dimension, int x, int z,
            CompoundTag chunk, CompiledMigrationSet set, MigrationStatistics stats,
            EncounterReporter encounters, BlockStateTag fallback, boolean verbose, CompatibilitySnapshot snapshot) {
        var schemaErrors = new ArrayList<String>();
        var chests = IronChestMigration.prepare(chunk, set, snapshot);
        schemaErrors.addAll(chests.errors());
        var lanterns = WallLanternMigration.prepare(chunk, set, snapshot);
        schemaErrors.addAll(lanterns.errors());
        var newFrames = NewFrameCamouflageMigration.prepare(chunk, set, snapshot, x, z);
        schemaErrors.addAll(newFrames.errors());
        for(var raw:chunk.getList("block_entities",10)) {
            try {CreateTankFluidMigration.convert(((CompoundTag)raw).copy());}
            catch(IllegalArgumentException failure){schemaErrors.add(failure.getMessage());}
        }
        for (var raw : chunk.getList("block_entities",10)) {
            CompoundTag entity=(CompoundTag)raw;
            String block=FramedBlocksMigration.blockAt(chunk,entity);
            var rule=set.match(block,BlockStateTag.ofId(block));
            String id=entity.getString("id");
            String next=rule!=null && rule.targetId()!=null ? rule.targetId() : block;
            boolean staticDecor=(id.startsWith("moa_decor_bath:")||id.startsWith("engineersdecor:"))
                    && snapshot.statelessBlocks().contains(next)
                    && (next.startsWith("moa_bath:")||next.startsWith("immersive_engineer_decor_controls_tool_reforged:"));
            boolean signRecovery=SupplementariesSignMigration.isLegacyId(id)&&!entity.getList("Items",10).isEmpty();
            boolean craftingRecovery=id.equals("engineersdecor:tet_metal_crafting_table")
                    && next.equals("immersive_engineer_decor_controls_tool_reforged:metal_crafting_table");
            if(staticDecor||signRecovery||craftingRecovery) {
                try {
                    if(staticDecor)ObsoleteDecorEntityMigration.validateStatic(entity);
                    var source=entity.copy();
                    if(craftingRecovery) {
                        var output=new net.minecraft.nbt.ListTag();
                        for(Tag item:source.getList("Items",10))if(((CompoundTag)item).getInt("Slot")==10)output.add(item.copy());
                        source.put("Items",output);
                    }
                    ObsoleteDecorEntityMigration.recover(new CompoundTag(),source);
                }catch(IllegalArgumentException failure){schemaErrors.add(id+" at "+entity.getInt("x")+","+entity.getInt("y")+","+entity.getInt("z")+": "+failure.getMessage());}
            }
            if((id.equals("calemicrime:mine_generator")||id.equals("cplots:mine_generator"))
                    && (block.equals("cplots:mine_generator") || rule!=null && "cplots:mine_generator".equals(rule.targetId()))) {
                try {
                    if(!"cplots:mine_generator".equals(snapshot.entityByBlock().get("cplots:mine_generator")))throw new IllegalArgumentException("Target mine entity type unavailable");
                    MineGeneratorLegacyMigration.convert(entity.copy());
                }catch(IllegalArgumentException failure){schemaErrors.add(id+" at "+entity.getInt("x")+","+entity.getInt("y")+","+entity.getInt("z")+": "+failure.getMessage());}
            }
            if(rule==null || rule.targetId()==null)continue;
            if(!id.equals("pipez:fluid_pipe") && !id.equals("calemieconomy:bank") && !id.equals("calemieconomy:currency_network_cable"))continue;
            String expected=id.equals("pipez:fluid_pipe")?"mekanism:advanced_mechanical_pipe":id.equals("calemieconomy:bank")?"ceconomy:bank":"ceconomy:currency_network_cable";
            try {
                if(!expected.equals(snapshot.entityByBlock().get(rule.targetId())))throw new IllegalArgumentException("Target entity type unavailable");
                if(id.equals("pipez:fluid_pipe"))PipezMigration.validate(entity);
                if(id.equals("calemieconomy:bank"))for(var item:entity.getList("Items",10)) {
                    int slot=((CompoundTag)item).getInt("Slot");
                    if(slot<0||slot>1)throw new IllegalArgumentException("Bank inventory exceeds target capacity");
                }
            } catch (IllegalArgumentException e) {schemaErrors.add(id+" at "+entity.getInt("x")+","+entity.getInt("y")+","+entity.getInt("z")+": "+e.getMessage());}
        }
        if(!schemaErrors.isEmpty()) {
            stats.chunkInspected();stats.chunkAborted();schemaErrors.forEach(w->stats.error());
            return new PaletteMigrator.ChunkOutcome(false,true,0,0,0,0,0,0,0,List.copyOf(schemaErrors));
        }
        var frames = FramedBlocksMigration.prepare(chunk, set, snapshot, dimension, x, z);
        if (frames.aborted()) {
            stats.chunkInspected();
            stats.chunkAborted();
            return new PaletteMigrator.ChunkOutcome(false, true, 0, 0, 0, 0, 0, 0, 0, frames.warnings());
        }
        var outcome = PaletteMigrator.migrateChunk(dimension, x, z, chunk, set, stats, encounters, fallback, verbose);
        if (outcome.aborted()) return outcome;
        frames.commit(chunk);
        chests.commit(chunk);
        lanterns.commit(chunk);
        newFrames.commit(chunk);
        int retired = RetiredBlockEntityMigration.migrate(chunk);
        var auxiliary = AuxiliaryBlockEntityMigration.migrate(chunk, snapshot, set);
        var delightful = DelightfulItemMigration.migrate(chunk);
        var approvedItems = ApprovedItemMigration.migrateChunk(chunk);
        int nativeInventoryItems=InventoryItemStackMigration.migrate(chunk)+SupplementariesEmptyJarMigration.convert(chunk)+CreateTankFluidMigration.convertChunk(chunk);
        var books = WrittenBookMigration.migrate(chunk);
        var etched = EtchedItemMigration.migrate(chunk);
        boolean etchedRemoved = EtchedItemMigration.removeCaveDisc(chunk, dimension);
        int emptyStacks=EmptyItemStackMigration.migrate(chunk.getList("block_entities",10));
        for(Tag raw:chunk.getList("block_entities",10)) {
            var entity=(CompoundTag)raw;
            if(EconomyInfrastructureMigration.repairReversedBankSlots(entity))emptyStacks++;
            if(java.util.Set.of("ceconomy:bank","ceconomy:currency_network_cable","ceconomy:trading_post").contains(entity.getString("id"))
                    && EconomyOwnerMigration.convert(entity))emptyStacks++;
        }
        boolean capturedChanged=emptyStacks>0 || nativeInventoryItems>0 || etched.changed()>0 || etchedRemoved;
        for(int i=0;i<chunk.getList("block_entities",10).size();i++) {
            var source=chunk.getList("block_entities",10).getCompound(i);
            var converted=CreateContraptionMigration.migrate(source);
            if(!converted.equals(source)){chunk.getList("block_entities",10).set(i,converted);capturedChanged=true;}
        }
        stats.framedMaterialsMigrated(frames.changedSlots());
        stats.framedMaterialsMigrated(newFrames.additions().size());
        stats.signsMigrated(auxiliary.signs());
        stats.blockEntityIdsMigrated(auxiliary.renamedEntities());
        stats.blockEntityIdsMigrated(chests.replacements().size());
        stats.blockEntityIdsMigrated(lanterns.replacements().size());
        if ((frames.changed() || !newFrames.additions().isEmpty() || auxiliary.changed() || !chests.replacements().isEmpty() || !lanterns.replacements().isEmpty() || delightful.items() > 0 || approvedItems.changed() || books.books() > 0 || retired > 0 || capturedChanged) && !outcome.changed()) stats.chunkChanged();
        var errors = new ArrayList<>(outcome.errors());
        errors.addAll(frames.warnings());
        errors.addAll(auxiliary.warnings());
        errors.addAll(books.warnings());
        errors.addAll(delightful.warnings());
        errors.addAll(chests.warnings());
        errors.addAll(approvedItems.warnings());
        errors.addAll(etched.warnings());
        frames.warnings().forEach(w -> stats.error());
        auxiliary.warnings().forEach(w -> stats.error());
        books.warnings().forEach(w -> stats.error());
        delightful.warnings().forEach(w -> stats.error());
        chests.warnings().forEach(w -> stats.error());
        approvedItems.warnings().forEach(w -> stats.error());
        etched.warnings().forEach(w -> stats.error());
        return new PaletteMigrator.ChunkOutcome(outcome.changed() || frames.changed() || !newFrames.additions().isEmpty() || auxiliary.changed() || !chests.replacements().isEmpty() || !lanterns.replacements().isEmpty() || delightful.items() > 0 || approvedItems.changed() || books.books() > 0 || retired > 0 || capturedChanged, false,
                outcome.sectionsInspected(), outcome.sectionsChanged(), outcome.fastPathSections(),
                outcome.repackedSections(), outcome.malformedSections(), outcome.entriesTransformed(),
                outcome.positionsTransformed(), errors);
    }
}
