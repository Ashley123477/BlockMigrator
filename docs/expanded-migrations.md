# Expanded migrations

Built for the supplied 1.18.2 and 1.21.1 jars. The original world was inspected read-only:
24 overworld region files, 14,653 chunks. No world files were migrated during development.

## Coverage and substitutions

| Source → destination | Automatic mappings | Result |
| --- | ---: | --- |
| MOA DECOR ART/BATH/COOKERY/SCIENCE/TOYS → current `moa_*` mods | 771 | Every old blockstate asset mapped; 680 matched by normalized names, identical geometry and texture pixels, or unique labels; remaining families reviewed by resource names and labels. |
| Engineer's Decor 1.1.28 → reconstructed 1.1.55 | 108 | 102 matching resource paths, six substitutes. Developer-only `test_block` remains report-only. |
| NeonCraft2 2.2 → NeonCraft 1.1.1 | 320 | All glyphs/arrows preserved. Blue becomes light blue, green becomes lime, pink/purple become magenta because the recreation has fewer colours. |
| Create Deco 1.3.3 → 2.1.3 and alternatives | 498 | Removed/renamed IDs mapped; IDs still present are unchanged. Worn bricks become umber; cast iron bars become industrial iron bars. |
| Tinkers' Construct clear glass → Connected Glass 1.1.14 | 34 | Clear glass and panes, including all 16 stained colours. |
| Chipped 2.0.1 → 4.0.2 rough cobblestone | 1 | `chipped:cobblestone_7` → `chipped:rough_cobblestone`. The target exists in the supplied modern jar; the original pack held its source back. |
| Fantasy Furniture 3.14.0 → Complete 10.1 | 293 | All 294 old blockstate assets covered: 276 direct successors, 17 alternatives, plus the unchanged furniture station. |

The 13 new packs contain 2,025 rules. They use distinct pack IDs, so existing seeded
Chipped configuration does not hide them. Normal pack validation still checks the actual
installed registry at startup; packs with missing required mods are inactive.

Other explicit approximations:

* Engineer's Decor factory/mind-step signs become caution signs; removed treated-wood
  windows/sills use Immersive Engineering windows/slabs; its ladder becomes a vanilla ladder.
* Create Deco weathered short/long/tiled bricks use weathered regular bricks of the same
  material and shape. Vertical brick slabs become walls. Removed sheet slabs use Immersive
  Engineering sheetmetal slabs; vertical sheet slabs become full sheetmetal blocks;
  sheet stairs use metal scaffolding stairs. Gold/netherite structural families generally
  use brass/industrial iron. Decals become placards.
* The removed MOA tabletop turntable becomes a tabletop DJ mixer. The old wolf model
  maps to the pale wolf.

Every individual source, target and rationale is recorded in
[`expansion_mapping_audit.json`](../tools/import/expansion_mapping_audit.json).
Substitutions carry `SAFE_AUTO_VISUAL_CHANGE` metadata in the packs.

## State and block-entity conversions

**Nifty stop signs:** the old facing-only state receives `alt=false`. Explicit modern
`alt=true` remains authoritative. Existing post upright/dry conversion remains enabled.

**Farmer's Delight canvas signs:** legacy `Text1`–`Text4`, JSON formatting, `Color`,
`GlowingText` and filtered messages become the modern `front_text` compound. A missing
back gets blank text. Existing modern text takes precedence. Both inspected canvas sign
classes extend vanilla `SignBlockEntity`, but vanilla's sign datafix does not cover this
mod's entity ID, which is why a compatibility conversion is needed.

**Supplementaries 1.5.18 hanging signs:** legacy wood IDs become vanilla ceiling or wall
hanging signs. Axis is converted to rotation/facing using the old models; waterlogging
is preserved. Vanilla wood types retain their wood; skyroot uses birch and other absent
wood types use oak. The nested `TextHolder` becomes modern text on both sides, preserving
JSON formatting, colour and glow. When lines 5–7 contain text, lines are grouped as
1+2, 3+4, 5+6, 7 to fit four lines. Long resulting lines can exceed the native sign width.
Antique ink has no equivalent. Item/map display contents have no native sign equivalent;
these produce a warning and must be recovered separately from the original world.

**Renamed mod block entities:** for MOA, NeonCraft, Fantasy Furniture and reconstructed Engineer's Decor,
the actual mapped block at the entity position selects its unique registered entity type.
Other NBT is retained. This does not guarantee compatibility of inventories, energy,
processing state, or other changed machine schemas. Unresolvable entity types are warned.

All conversions run on serialized chunk NBT. Registry facts are captured once during
compilation. Whole-chunk aborts precede sign/entity changes. Counters include
`signs_migrated` and `block_entity_ids_migrated`; warnings appear in the normal logs.

## Validation and use

152 unit tests pass, including legacy/modern precedence, text styles/colour/glow/filtering,
seven-line reflow, entity resolution, repeat-load idempotence, malformed text, absent mods,
whole-chunk aborts, and the existing palette/material migration tests.
`tools/validate_expansion_packs.py` audits the generated mappings against local jar assets:
all modded targets exist, old sources are absent from modern assets, required namespaces
are declared, and all sampled blocks in the complete replacement namespaces are covered
or still exist. This asset audit supplements the startup registry validation.

No in-game verification has been performed. Use the built jar on a fresh copy of the
original world with the supplied modern mods; check `/blockmigrator list` and
`/blockmigrator validate` before exploring. Previously saved 1.21.1 chunks may have lost
their text, materials or original states already; this mod cannot infer those old values.

Research helpers: `research_mod_jars.py`, `match_moa.py`, `generate_expansion_packs.py`,
`validate_expansion_packs.py`, and `inspect_migration_world.py` in `tools/`.
Inventory and sample outputs are under `build/research/`; regeneration requires those
local research inputs. Committed packs and audit remain available without them.

## Fantasy Furniture details

The Complete 10.1 jar embeds the base mod and seven furniture-set jars. These were
inspected recursively. Most old `fantasyfurniture:<set>/<block>` IDs become
`fantasyfurniture_<set>:<block>`; themed decorations move into their themed namespace.
The furniture station keeps its existing ID. The pack parser now accepts `/` in resource
paths, as Minecraft does, while continuing to reject it in namespaces.

State preservation retains supported facing, dye, waterlogging and multiblock properties.
The new component bytecode still declares `dye_color` and `multi_block_index` even where
the model JSON omits them. Doors now use `multi_block_index` instead of `half`: lower
maps to 0 and upper to 1, with newly supported waterlogging defaulting false.

The 17 alternatives are three Nordic table sizes becoming the new connecting table
(each occupied cell remains a table), two Dunmer pots becoming flower pots, two soul-gem
displays becoming upright amethyst clusters, sweetrolls/creme treats becoming muffins,
mead bottles becoming honeymead tankards, bone candles/chalices using Venthyr equivalents,
skull blossoms using matching bare skulls, and two bone piles becoming bone blocks.
These change appearance and may change collision/interaction. Removed display-container
contents and old inventory/machine schemas are not converted by the block mappings.

`tools/generate_fantasy_pack.py` regenerates this pack directly from the supplied jars
and asserts complete source coverage and existence of every modded target asset.
[`fantasy_mapping_audit.json`](../tools/import/fantasy_mapping_audit.json) records each
mapping and the door-state transforms. Runtime registry validation and an in-game check
on a fresh world copy remain necessary.
