# Verified compatibility conversions

## Inputs

* FramedBlocks 5.11.5 (Minecraft 1.18.2) → 10.6.2 (1.21.1).
* Nifty 1.25.2 → NiftyBlocks 1.35.6 NeoForge (1.21.1).
* Read-only sample of 24 overworld region files / 14,653 chunks from the supplied
  original 1.18.2 world. No source world files were written.

Nifty jars inspected locally with `javap -p -c`, including bootstrap-method tracing
from block registrations to constructor lambdas, and ZIP reads of blockstate models:

| Jar | SHA-256 |
| --- | --- |
| nifty-1.25.2.jar | `5c00ab89526f7180fc6129e0715ca3584c117e60265cc535d5bfa14643fb6099` |
| niftyblocks-1.35.6-1.21.1-neoforge.jar | `e594449ac6ddcd8ebb128fbc61745e86067431bb1697ba3e1f1d4df553fd7f67` |

## FramedBlocks

Upstream source revisions examined:

* [5.11.5 source](https://github.com/XFactHD/FramedBlocks/tree/8c361d42788c57547a081b0aa0164329f27b03ea),
  version declared in `build.gradle`.
* [10.6.2 source](https://github.com/XFactHD/FramedBlocks/tree/8b31de2696f652216d7b144f8626f775ba8d3427),
  version declared in `gradle.properties`.

`FramedBlockEntity.saveAdditional/load` in the old source writes/reads `camo_state`
and `camo_stack`. `FramedDoubleBlockEntity` adds `camo_state_two` and `camo_stack_two`.
The material state, rather than the item stack, preserves the displayed block and its
rotation. The world sample contains these exact fields, including ordinary
`minecraft:polished_andesite` on `framedblocks:framed_tile` entities.

The new `FramedBlockEntity` and `IFramedDoubleBlockEntity` use `camo` and `camo_two`.
`CamoContainerHelper.CODEC` dispatches on a factory's registry name (`type`).
`SimpleBlockCamoContainerFactory` serializes block state in `state`;
`FluidCamoContainerFactory` uses `fluid` and optional `flow_dir` (default `down`).
`FBContent` registers `framedblocks:block`, `framedblocks:fluid`, and
`framedblocks:empty`. These are disk formats, not the integer-type network format.

Conversion preserves non-material fields and retains the old fields in the prepared
NBT. Normal FramedBlocks saves are responsible for serializing their supported fields;
old fields are not a persistent backup. `updated=0` requests recalculation through
FramedBlocks' own version check. No new data version is asserted for other special data.

Entity registrations were reorganized, including general double entities under
`framedblocks:framed_double_tile`. At compile time we snapshot the unique current
FramedBlocks entity type accepting each registered frame block. At migration time we
read the palette index at the entity's position (including negative coordinates) to
choose that type. No registry or live-world access occurs on chunk-load threads.

Automatic pack rules are applied to legacy material states before wrapping. Other
materials use the existing encounter policies; unknown states are reported, replaced
with a configured fallback, or abort the migration according to policy. Both palette
and material aborts leave all chunk NBT untouched by BlockMigrator. As before,
ABORT_CHUNK does not prevent Minecraft from subsequently loading/saving the chunk.

## Nifty posts

Both jars register `nifty:sign_post_wood` and `nifty:sign_post_metal` as `BlockPole`.
In 1.25.2 the shape is always upright, and the only registered state property is
horizontal `facing`; the old model has one unrotated variant. All eight combinations
of the two IDs and four facing values were observed in the original world sample.

In 1.35.6 `BlockPole` registers `axis`, `waterlogged` and six `chain_*` properties,
but its constructor does not explicitly set a default state. Old saved facing-only
states therefore cannot select the intended axis or waterlogging. The new model's
`axis=y` variant is upright; `x` and `z` are rotated sideways.

The built-in transform accepts **only the exact facing-only legacy signature** and
sets `axis=y`, `waterlogged=false`, all `chain_*` false, removing obsolete `facing`.
It only runs when the target ID is installed and no pack claims the state. It does
not depend on the chunk's `DataVersion`, which vanilla may already have upgraded
before `ChunkSerializer.read`. Existing modern properties always prevent conversion.

## Validation and limits

Regression tests cover double materials, nested automatic ID mappings, rotation,
empty/fluid containers, flags, modern-container precedence, missing materials,
fallback and abort policies, malformed input, missing optional mods, negative-position
entity resolution, material-only chunks, and repeat loads. Nifty tests cover every
old facing, modern-state preservation, and position-exact palette deduplication.

The original world was inspected but not opened in-game or migrated. These conversions
do not recover information already discarded in a previously saved 1.21.1 chunk, and
they do not migrate framed inventory items, inventories, or arbitrary special-block data.
Canvas and Supplementaries sign text are now handled by the
[expanded migrations](expanded-migrations.md). FramedBlocks' current material restrictions still apply.

`tools/inspect_migration_world.py` is a dependency-free, read-only sample inspector:
`python tools/inspect_migration_world.py <world-folder> --regions 24`.
It scans overworld region files only and skips external/unsupported chunk compression.
