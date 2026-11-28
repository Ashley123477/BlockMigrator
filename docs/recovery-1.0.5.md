# Recovery additions in 1.0.5

These mappings use the supplied installed jars. No worlds are modified by the build. Apply the jar when loading a fresh source-world copy; mappings cannot restore blocks or inventories already saved as air/empty.

## Replacements

| Original block | Replacement | Source locations |
|---|---|---:|
| alcocraft:hop_block | alcocraftplus:hop | 7 |
| alcocraft:hop_plant_block | alcocraftplus:hop_plant | 21 |
| alcocraft:spruce_keg | alcocraftplus:keg | 188 |
| alcocraft:spruce_mug_block_kvass | alcocraftplus:kvass | 2 |
| alcocraft:spruce_mug_block_nether_porter | alcocraftplus:nether_porter | 1 |
| alcocraft:spruce_mug_block_sun_pale_ale | alcocraftplus:sun_pale_ale | 8 |
| biggerreactors:uranium_ore | mekanism:uranium_ore | 345946 |
| calemieconomy:raritanium_ore | ceconomynextgen:raritanium_ore | 153574 |
| calemieconomy:raritanium_ore_deepslate | ceconomynextgen:deepslate_raritanium_ore | 739026 |
| cfm:andesite_coffee_table | nfm:andesite_coffee_table | 42 |
| cfm:andesite_table | nfm:andesite_table | 85 |
| cfm:diorite_cabinet | nfm:diorite_cabinet | 2 |
| cfm:diorite_chair | nfm:diorite_chair | 13 |
| cfm:diorite_table | nfm:diorite_table | 12 |
| cfm:trampoline | cfm:blue_trampoline | 13 |
| dustrial_decor:bolted_industrial_iron_block | quark:iron_plate | 110 |
| dustrial_decor:bolted_industrial_iron_stairs | quark:iron_plate_stairs | 132 |
| dustrial_decor:cardboard_box | create:cardboard_block | 22 |
| dustrial_decor:gold_chain | minecraft:chain | 9 |
| dustrial_decor:industrial_iron_block | create:industrial_iron_block | 3299 |
| dustrial_decor:industrial_iron_pillar | quark:iron_pillar | 848 |
| dustrial_decor:sheet_metal_plating | createdeco:industrial_iron_sheet_metal | 200 |
| supplementaries:wall_lantern | supplementaries:sconce_wall | 355 |
| thermal:deepslate_lead_ore | mekanism:deepslate_lead_ore | 564541 |
| thermal:deepslate_nickel_ore | immersiveengineering:deepslate_ore_nickel | 74905 |
| thermal:deepslate_silver_ore | immersiveengineering:deepslate_ore_silver | 374859 |
| thermal:deepslate_sulfur_ore | nifty:sulfur_ore | 68944 |
| thermal:deepslate_tin_ore | mekanism:deepslate_tin_ore | 152684 |
| thermal:lead_ore | mekanism:lead_ore | 103043 |
| thermal:nickel_ore | immersiveengineering:ore_nickel | 119914 |
| thermal:silver_ore | immersiveengineering:ore_silver | 68482 |
| thermal:sulfur_ore | nifty:sulfur_ore | 71975 |
| thermal:tin_ore | mekanism:tin_ore | 343067 |

These rules cover **3,186,329** locations in the previous source audit. This is projected coverage, not a new runtime verification.

## Saved data

- CalemiCrime mine generators: migrate their Items inventory to modern item components and apply the same enabled ore mappings as world blocks. Preserve slot/count (generation weights), region, timer and outer-layer settings.
- Alcocraft kegs: rename the block/entity through the actual target registry; move inventory.Items to Items; convert water/beer/progress fields and ingredient item IDs. The supplied implementations share the four slots, fluid units and beer-type numbering.
- CFM diorite cabinets: resolve the registered entity type for the new NFM block and convert stored Items to modern components.

## Intentional limitations

- No fluorite substitutions. AE2 quartz and Thermal apatite, niter and cinnabar remain unmapped, including generator item IDs. Missing IDs can still disappear when Minecraft loads them; this does not preserve unsupported content.
- Other Thermal blocks, TConstruct, Buddycards, Pipez and Waterframes remain outside this addition.
- Sulfur has no installed deepslate variant, so both source variants use nifty:sulfur_ore.
- Gold chains become vanilla chains; wall lanterns become lit wall sconces. Cardboard boxes use Create cardboard blocks (decorative, not storage).
- Old KubeJS RecipeAddition.js used custom names/lore for brewery sale items. This jar migrates placed kegs and their contents; it does not install new KubeJS recipes or rewrite custom brewery trading rules.
- No tests run, as requested. Jar built with Gradle assemble --offline. In-game verification remains outstanding.
