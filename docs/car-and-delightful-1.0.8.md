# Car retirement and updated Delightful — 1.0.8

Version 1.0.8 removes the legacy Car content the user retired and preserves the world’s Delightful content using the installed Delightful 1.21.1 version 3.8.2.

The `approved_car_retirements` pack maps all 105 block IDs from the supplied Car 1.18.2 jar to air. The source census contains six types at 747 positions/material slots. After accepted palette conversion, obsolete Car block entities are removed. Car item stacks are removed from container inventories without compacting unrelated slot numbers. Player-data and entity-region hooks also remove Car keys, saved vehicles and mounted Car references before decoding; non-Car passengers are retained. These operations run on world/player load with BlockMigrator active. The source world was not edited by this work.

The updated Delightful jar retains all four types observed in the world under their original IDs: `mini_melon` (232), `wild_salmonberries` (180), `salmonberry_sack` (2), and `acorn_sack` (1). Those 415 blocks need no replacement pack. Their old substitutes should not be applied. Seven of the nine old Delightful block types retain IDs in the updated jar. Existing cabinet facing/open values and salmonberry-bush age values remain accepted by modern assets; modern bushes add age 4, so asset compatibility alone does not certify identical growth/harvest behavior for imported bushes. No placed salmonberry bushes were found in this census.

Legacy Delightful inventory stacks are converted from `Count`/`tag` to `count`/components with slot preservation. Three successor renames apply only if the actual item registry contains the target:

| Old item | Current item |
|---|---|
| `delightful:jelly_bottle` | `delightful:jam_jar` |
| `delightful:glow_jelly_bottle` | `delightful:glow_jam_jar` |
| `delightful:nut_butter_and_jelly_sandwich` | `delightful:nut_butter_and_jam_sandwich` |

These conversions run in block-entity containers, player data and standalone entity inventories. The complete container scan found one old jelly bottle. The standalone scan found one saved Car vehicle, Car equipment inside its entity region, two Car player keys and one Delightful cheeseburger. No other Delightful legacy item IDs were found in those inventories.

The updated mod does not supply the old `pizza_peel`/`pizza_stone` blocks or matching assets for `pizza`, `chunk_nugget`, `deorum_knife`, and `reinforced_deorum_knife`. None were found among this world’s placed blocks or inspected inventories. No substitute or silent deletion was invented for those Delightful IDs: unavailable items are retained in migration input and reported, although a missing target item cannot be loaded by Minecraft. This is world migration support, not a recreation of the removed mod content or a port of all historical KubeJS recipes.

Validation: 183 tests passed, including complete Car rule coverage, guarded entity removal, inventory/slot preservation, idempotent Delightful conversion, preservation of unrelated passengers and exact Minecraft pre-decode hook signatures. All 70,861 terrain chunks and all 201 MCA containers were rescanned with zero read/payload errors. All 1,257 source-world file hashes, sizes and mtimes remained unchanged. No in-game migration session was launched.

The output is `build/libs/blockmigrator-1.0.8.jar`. It has not been installed into the supplied modpack, which still contains 1.0.7; replace the old BlockMigrator jar with 1.0.8 before using a copy of the old world. Delightful 3.8.2 is already installed. Do not keep both BlockMigrator versions in the mods directory.

Detailed evidence is under `reports/car-delightful-2026-10-04` and the refreshed block census is under `reports/source-audit-2026-10-04-car-delightful`.
