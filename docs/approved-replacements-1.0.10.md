# Approved replacements — BlockMigrator 1.0.10

Source world is read only; mappings run when a copy is loaded with BlockMigrator.

| Old block | Replacement | Latest census |
|---|---|---:|
| Iron Chests copper/iron/gold/diamond | Sophisticated Storage matching tier | 12 |
| quark:pink_blossom_leaves | minecraft:cherry_leaves, persistent=true, distance=7 | 134 |
| roadstuff:bitumen_ore | minecraft:air | 1,144 |
| thermal:cinnabar_ore | minecraft:air | 29,345 |
| thermal:deepslate_cinnabar_ore | minecraft:air | 14,577 |

The cherry mapping overrides both true and false legacy persistence values and preserves waterlogging. Persistent cherry leaves do not decay even at distance 7.

All 14 old Iron Chests block IDs are covered. Crystal becomes diamond; obsidian becomes netherite; dirt becomes a wooden Sophisticated Storage chest. Trapped variants become ordinary chests and lose their trap redstone behavior; none were found in this world. Crystal display behavior is also not retained.

IronChestMigration prepares converted entities before changing palettes, verifies the actual target block entity registry entry, preserves slot positions and old capacity, and uses Minecraft item data fixes for modern count/components, including nested item data. The target schema was inspected in the installed Sophisticated Storage 1.6.1.2147 and Sophisticated Core 1.5.5.2363 jars: storageWrapper.contents.inventory.Items, numberOfInventorySlots and displayName (optional inventory Size is omitted so it cannot shrink the promoted capacity). Wrapper capacity is promoted to configured defaults when larger; it is not shrunk below the old capacity.

Malformed/duplicate/out-of-range slots, locked chests and unresolved loot tables abort the whole chunk before any palette changes. Missing item registrations are reported separately: converting a chest does not restore removed mods or make their item IDs loadable. The original world remains the recovery source for those items. No claim of complete item recovery or in-game validation is made.

Normal ae2:quartz_ore still maps to crimeadditions:certus_quartz_ore. ae2:deepslate_quartz_ore is intentionally not mapped.

Validation: test/build passed with 186 tests, including full 108-slot diamond inventory conversion, component damage preservation, invalid-slot rejection and every leaf distance/persistence/waterlogging combination. The jar is built under build/libs and has not been installed into the CurseForge pack.
