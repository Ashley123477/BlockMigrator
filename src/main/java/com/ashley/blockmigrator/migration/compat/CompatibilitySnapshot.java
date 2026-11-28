package com.ashley.blockmigrator.migration.compat;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.LiquidBlock;

/** Registry facts captured once when a migration set is compiled, never on chunk threads. */
public record CompatibilitySnapshot(Set<String> framedEntityIds,
                                    Map<String, String> framedEntityByBlock,
                                    Map<String, String> fluidByBlock,
                                    Set<String> entityIds, Map<String, String> entityByBlock,
                                    Map<String, String> wallLanternByLantern, Set<String> statelessBlocks) {
    public CompatibilitySnapshot(Set<String> framedEntityIds, Map<String, String> framedEntityByBlock,
                                 Map<String, String> fluidByBlock, Set<String> entityIds, Map<String, String> entityByBlock,
                                 Map<String, String> wallLanternByLantern) {
        this(framedEntityIds, framedEntityByBlock, fluidByBlock, entityIds, entityByBlock, wallLanternByLantern, Set.of());
    }
    public CompatibilitySnapshot(Set<String> framedEntityIds, Map<String, String> framedEntityByBlock,
                                 Map<String, String> fluidByBlock, Set<String> entityIds, Map<String, String> entityByBlock) {
        this(framedEntityIds, framedEntityByBlock, fluidByBlock, entityIds, entityByBlock, Map.of());
    }
    public CompatibilitySnapshot(Set<String> framedEntityIds, Map<String, String> framedEntityByBlock,
                                 Map<String, String> fluidByBlock) {
        this(framedEntityIds, framedEntityByBlock, fluidByBlock, Set.of(), Map.of());
    }
    public CompatibilitySnapshot {
        framedEntityIds = Set.copyOf(framedEntityIds);
        framedEntityByBlock = Map.copyOf(framedEntityByBlock);
        fluidByBlock = Map.copyOf(fluidByBlock);
        entityIds = Set.copyOf(entityIds);
        entityByBlock = Map.copyOf(entityByBlock);
        wallLanternByLantern = Map.copyOf(wallLanternByLantern);
        statelessBlocks = Set.copyOf(statelessBlocks);
    }

    public static CompatibilitySnapshot capture() {
        Set<String> ids = new HashSet<>();
        Map<String, String> entities = new HashMap<>();
        Map<String, String> fluids = new HashMap<>();
        Set<String> allIds = new HashSet<>();
        Map<String, String> entitiesByBlock = new HashMap<>();
        Set<String> stateless = new HashSet<>();
        BuiltInRegistries.BLOCK_ENTITY_TYPE.entrySet().forEach(entry -> {
            allIds.add(entry.getKey().location().toString());
            if (entry.getKey().location().getNamespace().equals("framedblocks")) {
                ids.add(entry.getKey().location().toString());
            }
        });
        BuiltInRegistries.BLOCK.entrySet().forEach(entry -> {
            String id = entry.getKey().location().toString();
            if (!entry.getValue().defaultBlockState().hasBlockEntity()) stateless.add(id);
            // This approved skull replacement implements EntityBlock but its
            // actual factory returns null. The interface flag alone incorrectly
            // suggests that its obsolete Apex block entity still needs a target.
            if(id.equals("fantasyfurniture_bone:wither/skull")
                    && entry.getValue() instanceof net.minecraft.world.level.block.EntityBlock factory) {
                try {
                    if(entry.getValue().getStateDefinition().getPossibleStates().stream()
                            .allMatch(state->factory.newBlockEntity(net.minecraft.core.BlockPos.ZERO,state)==null))stateless.add(id);
                }catch(RuntimeException | LinkageError failure) {
                    com.ashley.blockmigrator.BlockMigrator.LOGGER.warn("Skull factory schema unavailable; preserving legacy entity",failure);
                }
            }
            if (entry.getValue() instanceof LiquidBlock liquid) {
                fluids.put(id, BuiltInRegistries.FLUID.getKey(liquid.defaultBlockState().getFluidState().getType()).toString());
            }
            if (entry.getKey().location().getNamespace().equals("framedblocks")) {
                var candidates = BuiltInRegistries.BLOCK_ENTITY_TYPE.entrySet().stream()
                        .filter(be -> ids.contains(be.getKey().location().toString()))
                        .filter(be -> be.getValue().isValid(entry.getValue().defaultBlockState()))
                        .map(be -> be.getKey().location().toString()).toList();
                if (candidates.size() == 1) entities.put(id, candidates.getFirst());
            }
            String ns = entry.getKey().location().getNamespace();
            if (ns.equals("immersive_engineer_decor_controls_tool_reforged") || ns.startsWith("moa_")
                    || ns.equals("neoncraft") || ns.startsWith("fantasyfurniture")
                    || ns.equals("nfm") || ns.equals("cfm") || ns.equals("alcocraftplus")
                    || ns.equals("cplots") || ns.equals("ceconomy") || ns.equals("mekanism") || ns.equals("sophisticatedstorage")
                    || ns.equals("amendments") || ns.equals("crimeadditions") || ns.equals("farmersdelight") || id.equals("nifty:gas_pump")) {
                var candidates = BuiltInRegistries.BLOCK_ENTITY_TYPE.entrySet().stream()
                        .filter(be -> be.getValue().isValid(entry.getValue().defaultBlockState()))
                        .map(be -> be.getKey().location().toString()).toList();
                if (candidates.size() == 1) entitiesByBlock.put(id, candidates.getFirst());
            }
        });
        Map<String, String> wallLanterns = new HashMap<>();
        // Amendments dynamically registers each installed lantern variant. Capture its
        // actual registry map rather than guessing dynamically generated identifiers.
        if (net.neoforged.fml.ModList.get() != null && net.neoforged.fml.ModList.get().isLoaded("amendments")) {
            try {
                Object raw = Class.forName("net.mehvahdjukaar.amendments.reg.ModRegistry")
                        .getField("WALL_LANTERNS_BY_LANTERN").get(null);
                if (raw instanceof Map<?, ?> map) map.forEach((lantern, wall) -> {
                    if (wall instanceof net.minecraft.world.level.block.Block block) {
                        String wallId = BuiltInRegistries.BLOCK.getKey(block).toString();
                        if (entitiesByBlock.containsKey(wallId)) wallLanterns.put(lantern.toString(), wallId);
                    }
                });
            } catch (ReflectiveOperationException | LinkageError ex) {
                com.ashley.blockmigrator.BlockMigrator.LOGGER.warn("Amendments wall lantern registry unavailable; legacy wall chunks will be held", ex);
            }
        }
        return new CompatibilitySnapshot(ids, entities, fluids, allIds, entitiesByBlock, wallLanterns, stateless);
    }
}
