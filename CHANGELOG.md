# Changelog

All notable changes to BlockMigrator for Minecraft 1.21.1 (NeoForge).
Newest versions first. Dates are release dates (YYYY-MM-DD).

## Unreleased

- Fixed: a `/blockmigrator reload` that hits validation errors now keeps the previously
  published migration set, instead of dropping the broken pack's rules.
- Fixed: Tetra metal crafting table slot-10 items could be dropped twice if a later
  conversion step failed.
- Fixed: server start no longer fails on a symlinked or redirected world path when no city
  cleanup is queued.
- Fixed: a crash in verbose chunk logging when a palette entry has no name.
- Fixed: closed a file handle leaked on every migration pack scan.
- Changed: `/blockmigrator finalize_templates apply` now requires permission level 4
  (preview stays at level 2).

## 1.0.58 - 2026-10-18

- Fixed `/blockmigrator finalize_templates` stopping with "Unsupported template entity
  flashnpcs:npc". The one template NPC now uses its verified 1.21 data, with the original
  kept in a recovery marker.

## 1.0.57 - 2026-10-17

- More legacy block properties are kept: FramedBlocks stair geometry, hemp, strawberry,
  Quark posts, Supplementaries and unsized medium banana fronds (six new migration packs).
- Old age-based cannabis plants and redundant upper cells of two-cell furniture are removed.
  Approved lamps and chairs are kept as complete one-cell blocks.
- Restored the exact Fantasy Furniture 10.3 targets for 17 decorations and the Nordic tables.
  Six two-cell floor lights now map bottom/top to index 0/1.

## 1.0.56 - 2026-10-15

- Fantasy Furniture shelves and counters: `connection` is renamed to `connection_type`
  (counter `corner` becomes `inner_left`).

## 1.0.55 - 2026-10-15

- Fantasy Furniture sofas: `connection` becomes `connection_type` for all seven sofas.

## 1.0.54 - 2026-10-15

- Known obsolete external migration overrides are swapped for the updated bundled rules when
  they match byte-for-byte.

## 1.0.53 - 2026-10-13

- First-launch corpse cleanup: removes old corpses from saved entity regions in all
  dimensions before the level loads. It runs once and does not touch new deaths.

## 1.0.52 - 2026-10-12

- Startup repair (with journal and backups) for 21 city fence gates that had become the wrong
  FramedBlocks block, plus a conditional pack for future conversions.

## 1.0.51 - 2026-10-12

- Startup repair for the facing of 152 original Fantasy Furniture door cells, and a corrected
  mapping for ten door types.

## 1.0.50 - 2026-10-09

- Neon lettering restored for all 16 dyes (startup neon repair and an updated
  `neoncraft2_to_neoncraft` mapping).

## 1.0.49 - 2026-10-09

- Train door repair: Create railway station and observer links are restored before the
  world loads.

## 1.0.48 - 2026-10-09

- City geometry startup repair and legacy Create Deco flat catwalks.
- Updated FramedBlocks inner prism and Create Deco mappings.

## 1.0.47 - 2026-10-09

- Legacy Car gas pumps are now replaced with `nifty:gas_pump` instead of being retired.

## 1.0.46 - 2026-10-08

- Deployment build of the saved-NPC migration with the server's NPC, dialogue and linked quest
  definitions bundled. No code changes.

## 1.0.45 - 2026-10-08

- Automatic startup migration of saved Flash NPCs, editor templates, dialogue and linked FTB
  quests from a bundled archive. It runs as a transaction and is controlled by the
  `flashNpcStartupMigration` config option.

## 1.0.44 - 2026-10-08

- Replaced the incomplete 1.0.43 garage fix: stale lower cells of open Macaw garage doors
  become air, so the doors close again.

## 1.0.43 - 2026-10-08

- Macaw garage doors: the unregistered `part=bottom` state is converted to `middle`.

## 1.0.42 - 2026-10-07

- Create fluid tanks (ordinary and creative) have their fluid data migrated. Old Car biodiesel
  tanks are cleared.
- New Flash NPC export command.
- Legacy CPlots region protector geometry migration.

## 1.0.41 - 2026-10-07

- Furnace inventory and progress conversion.
- Empty Supplementaries jars converted.
- Approved avocado bundle becomes a crate. Mekanism material equivalents and a nut butter
  replacement added. Satchel and rich slag retired.

## 1.0.40 - 2026-10-07

- Updated the item successor list.

## 1.0.39 - 2026-10-06

- Etched music disc URL replacements (third batch).
- Fantasy Furniture and general inventory item stack migration.

## 1.0.37 - 1.0.38 - 2026-10-06

- Etched music disc URL replacements (first and second batches).

## 1.0.36 - 2026-10-06

- Repair build of the 1.0.35 changes.

## 1.0.35 - 2026-10-06

- Bank currency and slot layout corrected. Economy block owners resolved from verified UUIDs.
- Air and empty item stacks normalized. Obsolete MOA decor entities removed. Items held by
  hanging signs recovered. Goblets converted.
- Unsafe inventory recovery is rejected before a chunk changes.
- Recipe corrections for Create Deco, NeonCraft and Create Cafe.

## 1.0.34 - 2026-10-05

- Thermal oil sands now map to CrimeAdditions.

## 1.0.33 - 2026-10-05

- Old external economy configs are upgraded to `ceconomy` in memory.
- CalemiCrime to CPlots conversions are allowed while both mods are installed.
- Create schematic item mirror, rotation and position values normalized.

## 1.0.32 - 2026-10-05

- Mine generator geometry: `RegionOffset` and `RegionEdge` mapped to the modern offset and
  size fields.

## 1.0.31 - 2026-10-05

- New `/blockmigrator finalize_templates` command (preview and apply, with verified backups).
- Hanging sign render fixes and the rent acceptor sync moved to CrimeAdditions.

## 1.0.30 - 2026-10-05

- Optional client fix for clipped hanging sign text with Amendments installed.

## 1.0.29 - 2026-10-05

- FramedBlocks sign text converted to the modern front/back text format.

## 1.0.28 - 2026-10-05

- CalemiCrime plot blocks (region protector, rent acceptor, mine generator) move to CPlots.
- Blocks inside Create contraptions and trains, and structure templates, are migrated.

## 1.0.27 - 2026-10-05

- Economy targets switched from `ceconomynextgen` to standalone CEconomy.

## 1.0.26 - 2026-10-04

- Trading post cleanup removes retired car, plane, Tinkers' Construct and NeonCraft2 stock.

## 1.0.24 - 1.0.25 - 2026-10-04

- Placed backpacks and their contents retired.
- Trading post sale items protected, apart from approved exceptions.
- Thermal seeds map to matching planting items.

## 1.0.21 - 1.0.23 - 2026-10-04

- Retired old CGM and Additional Guns weapons, Tinkers' Construct tools, Thermal crops,
  Buddycards, and AE2 Things disks and storage cells.
- Economy coins map to CEconomy.
- 429 stored items reuse their approved block successors.

## 1.0.20 - 2026-10-04

- Fixed two migration pack rejection errors at startup.

## 1.0.19 - 2026-10-04

- Ender slime fluid becomes purple dye, earth crystals become AE2 quartz, ender clusters
  become amethyst.

## 1.0.18 - 2026-10-04

- Cobalt ore becomes stone.

## 1.0.17 - 2026-10-04

- Gunpowder blocks become Quark sacks, gold bars become Supplementaries gold bars, bloodshroom
  buttons become crimson buttons. Part builder removed.

## 1.0.16 - 2026-10-04

- Rich planter and basket successors.

## 1.0.15 - 2026-10-04

- Lantern successors, remaining CFM furniture mapped to Nifty, coins mapped to CEconomy.
- Thermal, Tinkers' Construct and CGM machines retired. Cultivation blocks mapped to
  CrimeAdditions.

## 1.0.14 - 2026-10-04

- One-time city cleanup command (`/blockmigrator cleanup preview`, `confirm`, `cancel`) that
  keeps X/Z -1024 to 1023.

## 1.0.13 - 2026-10-04

- Approved item migration: wallets (balance kept), MOA toys, filters and frames.

## 1.0.12 - 2026-10-04

- Copper lantern maps to Supplementaries Squared.

## 1.0.11 - 2026-10-04

- Mine generator Tinkers' Construct refills become stone. Neapolitan banana fronds get sizes.

## 1.0.10 - 2026-10-04

- Iron Chests become Sophisticated Storage.
- Pink blossom leaves become cherry leaves. Bitumen and cinnabar ores removed.

## 1.0.8 - 1.0.9 - 2026-10-04

- Legacy Car blocks, vehicles and items removed.
- Delightful inventory items converted, plus three item renames.

## 1.0.6 - 1.0.7 - 2026-09-28

- City preservation replacements, such as the framed gate door and CFM to Nifty coffee tables.

## 1.0.5 - 2026-09-27

- Recovery mappings: Alcocraft to AlcocraftPlus, Bigger Reactors uranium to Mekanism.

## 1.0.4 - 2026-09-27

- Book and quill text recovered.
- Supplementaries sign posts become way signs.
- New `blockmigrator-missing-locations.log` file.

## 1.0.3 - 2026-09-27

- Create Deco decal facing and Nifty sign variants fixed.
- Trading post conversion, rent acceptor sync and hanging sign text scaling added. Must also
  be installed on clients.

## 1.0.2 - 2026-09-27

- 2,018 Chipped recovery rules.

## 1.0.1 - 2026-09-27

- Fixed the Create Deco iron bars target and door-half state serialization.
- Written books converted.

## 1.0.0 - 2026-08-28

- First release: legacy block IDs are rewritten in chunk palettes before the game loads them,
  with the bundled Chipped migration pack.
