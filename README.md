# BlockMigrator

Version **1.0.57** preserves additional legacy property changes, restores exact Fantasy Furniture
10.3 targets, removes the approved legacy cannabis plants and redundant furniture upper cells,
and preserves unsized medium banana fronds. All fixes remain in BlockMigrator; Fantasy Furniture
stays at 10.3. See [property audit and limits](PROPERTY-COMPATIBILITY-1.0.57.txt).

The [retained config review](RETAINED-CONFIG-REVIEW-20261017.txt) adds a reviewed preparation
bundle with targeted economy settings, preserved `crime/` relocations and inactive-config
archiving. The release JAR remains 1.0.57; no live/reference configuration was changed.

Version **1.0.8** adds approved removal of legacy Car blocks, vehicles and item stacks, and updated Delightful inventory compatibility. Existing Delightful blocks keep their original IDs. See [Car and Delightful migration details](docs/car-and-delightful-1.0.8.md).

A NeoForge **1.21.1** mod that migrates **legacy block ids from old modded worlds** (e.g.
Chipped 1.18.2) into the block ids of the **current mod versions** — by rewriting serialized
chunk palettes **before Minecraft decodes them**.

It ships with a production migration pack for **Chipped 1.18.2 → 1.21.1**
(`chipped_1_18_2_to_1_21_1`, 5,488 automatic rules) generated from the research project
`ChippedIDMapping` (7,513 mapping records).

Built-in compatibility migrations also cover **FramedBlocks 5.11.5 → 10.6.2** material
containers and **Nifty 1.25.2 → NiftyBlocks 1.35.6** wooden/metal sign posts. These run
alongside JSON packs when the corresponding current blocks/entities are registered.

An additional **2,025 mappings across 13 packs** cover MOA DECOR, Engineer's Decor,
NeonCraft, Fantasy Furniture, removed Create Deco blocks, Tinkers' clear glass, and Chipped rough cobblestone.
Built-in conversions also repair legacy Nifty stop-sign variants, Farmer's Delight canvas
sign text/glow, and Supplementaries hanging signs. See [coverage, alternatives and limits](docs/expanded-migrations.md).

Version 1.0.2 adds **2,018 Chipped recovery rules** for previously report-only IDs, using
recorded matches or same-material substitutes. See [Chipped recovery](docs/chipped-recovery.md).

Version 1.0.3 fixes decal facing and Nifty sign variants, adds trading-post conversion and
rent-acceptor client synchronization, and scales long hanging-sign text. **Install this
version on clients as well as the server** for these display/UI fixes. See
[1.0.3 details and limits](docs/signs-and-economy-1.0.3.md).

Version 1.0.4 recovers notice-board book-and-quill text, converts Supplementaries sign posts
to way signs, and writes uncapped missing-block coordinates to
`<world>/blockmigrator-missing-locations.log`. See [1.0.4 details](docs/supplementaries-and-location-log-1.0.4.md).

### FramedBlocks materials and Nifty posts

* FramedBlocks: converts `camo_state` / `camo_state_two` to `camo` / `camo_two`, including
  empty and fluid materials. Automatic pack mappings (including Chipped) also apply to
  stored materials. Existing modern containers take precedence. Other block-entity fields
  are retained, and FramedBlocks is asked to recalculate solidity and lighting.
* Consolidated frame entity types are resolved from the actual block at the entity's
  coordinates using a snapshot of the installed registry. Ambiguous/unresolvable types
  are reported instead of guessed.
* Nifty: only `nifty:sign_post_wood` and `nifty:sign_post_metal` with the legacy, facing-only
  property set are converted. They become upright (`axis=y`), dry (`waterlogged=false`),
  with chain connections initially false. Modern horizontal or waterlogged posts are
  untouched. Palette merges repack the stored position indices.
* `/blockmigrator stats` and the JSON report include `framed_materials_migrated` (material
  slots, not block positions). Unresolved materials appear in encounter reports and the log.
  Existing report/fallback/abort policies apply to those materials as well.

Run these on a fresh **copy of the original 1.18.2 world**. If a chunk has already been saved
in 1.21.1 with empty frames or defaulted post properties, the original information may be
gone and these automatic legacy-format checks cannot reconstruct it. Unknown/held-back
materials left under REPORT policy may still be discarded by FramedBlocks when it loads
and saves them. This migration does not bypass FramedBlocks' current material restrictions,
and does not convert framed items in inventories or chest inventory formats. Sign-text
conversion is limited to the canvas and Supplementaries signs described above.

Implementation evidence and validation: [compatibility research](docs/compatibility-migrations.md).

---

## ⚠️ BACK UP YOUR WORLD FIRST

BlockMigrator rewrites your world's chunk files **in place, on load**, and the result is then
saved back over the originals as you play.

* **Only ever run this on a verified copy of your world.** Never point it at the only copy.
* If something goes wrong (a bad third-party pack, an unexpected chunk state), the original
  world files may already have been overwritten by the time you notice.
* A full copy of the `world/` (or your server's region files) directory is your only real
  safety net. Make it, verify it (checksums or at least file counts), and only then run the
  migrated server.

The mod is defensive (invalid packs are rejected wholesale, per-section transaction safety,
fail-closed on errors) — but "defensive" is not a substitute for a backup.

---

## What it does, and why it works

Old worlds contain block ids that no longer exist in the current mod (in Chipped's case, the
vast majority of the 1.18.2 block ids were renamed in the 1.19–1.21 rework). In 1.21.1, when a
chunk is loaded, unknown block ids in a palette are **silently replaced with air** by the
vanilla block-state codec — the data is destroyed at that moment, irrecoverably.

BlockMigrator therefore hooks **`ChunkSerializer.read` at HEAD** (a Mixin,
`mixin/ChunkSerializerMixin.java`): the single point where a serialized chunk becomes a
`ProtoChunk`, injected *before* the vanilla code decodes any palette. At that moment the chunk
NBT is available and still fully raw, so the mod can:

1. walk every section's `block_states` palette,
2. rewrite each entry's `Name`/`Properties` according to the migration pack,
3. fix up the packed `data` bit-array when the palette changed shape (N:1 merges, width
   changes),

and then let vanilla decode the *already-migrated* NBT exactly as if the world had always
contained the new ids. The compatibility pass also converts serialized FramedBlocks entity
NBT before it is decoded. No world objects, no chunk loading, no live entity/block-entity access, no
`setBlock` — only NBT surgery on data that is about to be decoded anyway.

This is strictly earlier than `ChunkDataEvent.Load`, which fires *after* the palettes were
decoded — far too late (unknown ids are already air by then).

**Global missing-block detection** works in the same hook and covers *every* namespace, not
just the packs' namespaces: at compile time (startup / `/reload`) the mod snapshots the ids of
**all currently registered blocks** into an immutable set; on the chunk-load path each palette
entry that no rule or held-back entry claims is checked against that snapshot with a single
in-memory `contains` call (no registry lookup, no IO, no world access). An id that is not in
the snapshot — i.e. the owning mod is absent or the block was removed — is classified
`GLOBAL_MISSING` and reported with the block *positions* it represents, because 1.21.1 will
decode it to air. Coverage is **on-load only**: chunks are inspected when they load, and a
full-world scan is intentionally not performed.

## Installation

1. Put `blockmigrator-<version>.jar` into your server's `mods/` folder together with the
   current versions of the mods you are migrating (e.g. Chipped 1.21.1).
2. Start the server once. The bundled migration packs are automatically copied to
   `config/blockmigrator/migrations/` (you can inspect or edit it there).
3. Check `logs/latest.log` for the published migration-set summary and any rejected packs.
4. Run `/blockmigrator list` and `/blockmigrator validate` (op level 2) to confirm.
5. **Play the world normally.** Every chunk that is loaded and saved gets migrated on load.
   On server stop, a JSON migration report is written to
   `logs/blockmigrator_migration_report.json`.

Chunk migration runs server-side and does nothing when `enabled = false`. The hanging-sign
renderer and rent-acceptor synchronization compatibility fixes remain active separately.

## Migration packs

Packs are plain JSON files in **format version 1**. Sources, in priority order:

1. `config/blockmigrator/migrations/*.json` — external, always wins (a pack id defined here
   shadows a bundled pack with the same id).
2. `migrations/*.json` inside the mod jar — bundled, copied into the config dir on first run
   (your local copy is never overwritten).

A pack with **any** invalid target (a `to` id not present in the registry with the required
mods loaded) is **rejected wholesale** — a broken pack can never partially apply and corrupt
chunks. Packs whose `required_mods` are not all present are skipped (inactive), so the same
mod can safely bundle packs for optional mods.

### Pack JSON format (v1)

```json
{
  "format_version": 1,
  "id": "chipped_1_18_2_to_1_21_1",
  "version": 1,
  "description": "human readable",
  "required_mods": ["chipped"],
  "strict": true,
  "policies": {
    "SAFE_SPOT_CHECK": "REPORT",
    "MANUAL_REVIEW": "REPORT",
    "NEEDS_FALLBACK": "REPORT"
  },
  "fallback_block": "minecraft:barrier",
  "rules": [
    {
      "from": "chipped:chipped_stone",
      "to": "chipped:cracked_stone",
      "action": "migrate",
      "migration_class": "SAFE_AUTO",
      "when": {"axis": "y"},
      "properties": {
        "auto_preserve": true,
        "rename": {"legacy_dir": "facing"},
        "values": {"facing": {"west": "north"}},
        "defaults": {"open": "true"},
        "remove": ["old_bit"]
      },
      "metadata": {"confidence": 0.99, "evidence": "lineage"}
    },
    { "from": "chipped:gone", "action": "removed", "migration_class": "MANUAL_REVIEW" },
    { "from": "chipped:unsure", "action": "report", "migration_class": "NEEDS_FALLBACK" }
  ],
  "legacy_ids": [
    { "id": "chipped:ambiguous_one", "migration_class": "MANUAL_REVIEW",
      "metadata": {"why": "3 candidate targets"} }
  ]
}
```

| Field | Meaning |
|---|---|
| `format_version` | Must be `1`. |
| `id` | Stable pack id (`[a-z0-9_]+`); used for shadowing and reports. |
| `version` | Pack revision, ≥ 1. |
| `required_mods` | Mod ids that must be loaded or the pack is inactive. |
| `strict` | `true` (default): any invalid target rejects the whole pack. `false`: invalid rules are dropped with errors, the rest stays active. |
| `policies` | Map migration class → encounter policy for non-`migrate` rules and `legacy_ids`. See *Policies*. |
| `fallback_block` | Full block-state id (e.g. `minecraft:barrier`) used by the `REPLACE_WITH_FALLBACK` policy. |
| `rules[]` | Explicit per-id rules. |
| `legacy_ids[]` | Ids with **no automatic action**: they are recorded in the encounter report only. |

**Rule fields**

* `from` — the legacy block id as stored in the world (`namespace:name`, no properties).
* `action` — `migrate` (rewrite to `to`), `removed` (block no longer exists; apply the policy),
  `report` (leave untouched; apply the policy).
* `to` — target block id for `migrate` rules. Must exist in the registry (with the required
  mods loaded) or the rule is invalid.
* `migration_class` — one of the `SAFE_*` classes below (see also *Class meanings*).
* `when` — optional property condition; the rule only applies if the stored state matches
  **all** given `prop: value` pairs.
* `properties` — optional property transform (see below).
* `metadata` — free-form, passed through to the encounter report (confidence, evidence,
  `lineage_target`, …). Never interpreted at runtime.

**Property transforms** (applied in this order to each migrated block state):

1. `remove` — drop listed properties;
2. `rename` — rename properties (`{"legacy_dir": "facing"}`);
3. `values` — remap values (`{"facing": {"west": "north"}}`);
4. `auto_preserve` (default `true`) — keep surviving properties as-is;
5. `defaults` — fill in properties the target requires that are still missing.

Properties the target does not know are dropped (counted in stats). The transform is
validated at compile time against the **real target state** — a pack cannot ship a transform
that produces an invalid state.

### Class meanings

| Class | Meaning | Runtime behaviour |
|---|---|---|
| `SAFE_AUTO` | 1:1 id rename (or property-only change) with verified evidence; visuals identical or near-identical. | Migrated automatically. |
| `SAFE_AUTO_VISUAL_CHANGE` | Verified mapping, but appearance/behaviour intentionally changed by the mod between versions. | Migrated automatically. |
| `SAFE_SPOT_CHECK` | High confidence but not fully mechanical — worth a human glance. | **Held back** (report-only by default). |
| `MANUAL_REVIEW` | Multiple plausible targets / ambiguous. | **Held back** (report-only by default). |
| `NEEDS_FALLBACK` | The block was removed or is genuinely uncertain; needs a decision. | **Held back** (report-only by default). |
| `GLOBAL_MISSING` | (runtime) An id in **any** namespace that no pack claims and that is absent from the current block registry — the owning mod is missing or the block was removed. | Recorded with block-position counts; policy `globalMissingPolicy` (default `REPORT`). |
| `UNRECOGNIZED` | (legacy, internal) Pre-dates global detection; no longer assigned at runtime. Kept so old reports still parse. | Not used by current code paths. |

The distinction matters: a held-back id (e.g. `NEEDS_FALLBACK`) is a block the pack *knows*
about; a `GLOBAL_MISSING` id is one the pack *cannot know* about because nothing in the
current install registers it. Known ids always keep their pack class — an id is never reported
under both.

Held-back ids are **not migrated**: they are left in the palette, recorded in the encounter
report (with sampled chunk coordinates), and then — when the chunk is saved — they become air
in 1.21.1 anyway (unknown ids). Changing the `policies` map (e.g. to
`REPLACE_WITH_FALLBACK` or `ABORT_CHUNK`) is how you change what happens to them.

### Policies

| Policy | Behaviour when a non-`migrate` id is encountered |
|---|---|
| `REPORT` | Leave the entry untouched; record an encounter. (Default for all held classes in the shipped pack.) |
| `REPLACE_WITH_FALLBACK` | Rewrite the entry to `fallback_block`. |
| `ABORT_CHUNK` | Leave the **whole chunk** untouched (nothing in it is migrated) and record an encounter. Use for classes you refuse to touch at all. |

## Commands (op level 2)

| Command | Purpose |
|---|---|
| `/blockmigrator list` | Loaded packs, active/inactive, rule counts, required mods. |
| `/blockmigrator validate` | Re-run pack parsing + validation; prints errors/warnings. |
| `/blockmigrator stats` | Live counters: chunks/sections inspected & changed, fast-path vs repacked, positions transformed, held-back encounters, global-missing ids/positions. |
| `/blockmigrator encountered [class] [page]` | Paged list of encountered ids (with chunk samples), filterable by class — includes `GLOBAL_MISSING`. |
| `/blockmigrator missing [page]` | Shortcut: only the `GLOBAL_MISSING` ids (blocks absent from the current registry that decode to air), with block-position counts. |
| `/blockmigrator reload` | Rescan pack files and recompile (picks up pack edits on a running server; also rebuilds the registry snapshot). |

## The bundled Chipped pack

`chipped_1_18_2_to_1_21_1` (v1, `strict: true`, `required_mods: ["chipped"]`) is generated by
`tools/import_chipped_production.py` from the production mapping
(`chipped_production_mapping.json`, 7,513 records) — see
`tools/import/chipped_production_import_manifest.json` for the exact input hash, counts and
the list of N:1 merges.

* **5,488 automatic rules**: 4,464 `SAFE_AUTO` + 1,024 `SAFE_AUTO_VISUAL_CHANGE`.
  (The mapping contains 5,494 auto-class records; 6 of them are identity no-ops — workbenches
  that kept their id in 1.21.1 — and are skipped, since a rule whose `from` still exists in
  the current registry would make the validator reject the pack.)
* **2,019 held-back legacy ids**: 342 `SAFE_SPOT_CHECK`, 309 `MANUAL_REVIEW`,
  1,368 `NEEDS_FALLBACK` — all `REPORT` policy in the original pack. The additional
  rough-cobblestone recovery pack overrides the held entry for `chipped:cobblestone_7`.
* 149 rules carry `divergence` + `lineage_target` metadata (where the "same physical block"
  lineage target differs from the runtime `migration_target` — only the latter is applied).
* 44 targets are claimed by 2 legacy ids (N:1 merges); the repack path handles these.
* 1,191 blocks that are **new in 1.21.1** (no 1.18.2 predecessor) are correctly absent.

What the automatic rules do: every 1.18.2 Chipped block with a verified 1:1 successor is
renamed in place (properties preserved/renamed/remapped as needed). What they deliberately do
**not** do: decide the 2,019 ambiguous/removed cases — those appear in the encounter report so
a human can decide, per id, whether to add a rule, switch a policy, or accept the loss.

## Encounter report

On server stop (and via `/blockmigrator` stats), a JSON report is written
(default `logs/blockmigrator_migration_report.json`): aggregate statistics plus, per
encountered id, counts, the policy applied, and up to `maxChunkSamples` chunk samples
(dimension, x, z, section Ys). Use it to find exactly where the held-back blocks are.

The report carries a dedicated `GLOBAL_MISSING` section (`encounters.by_class.GLOBAL_MISSING`)
plus top-level summary fields:

* `global_missing_ids` — distinct block ids absent from the current registry that no pack
  claims (they decode to air in 1.21.1).
* `global_missing_occurrences` — the **block positions** those ids represent (not palette
  entries; one palette entry can stand for up to 4,096 positions).
* `global_missing_note` — a plain-language explanation of both points.

Each id entry also carries `metadata.currently_registered = false` (the compile-time fact),
and known held-back ids get `metadata.currently_registered` too (`false` when the id is gone
from the registry, `true` when it still exists — e.g. a no-op identity id) so the report can
distinguish "known and gone" from "known and present".

**Coverage is on-load only.** Chunks are inspected as they load (and are migrated/saved back
when played); the report reflects the chunks that actually loaded, not a whole-world scan.

## Configuration

`config/blockmigrator-server.toml`:

| Key | Default | Meaning |
|---|---|---|
| `enabled` | `true` | Master switch. `false` = no chunk is ever touched. |
| `verboseChunkLogging` | `false` | One debug line per migrated section. |
| `maxChunkSamples` | `10` | Chunk samples kept per encountered id in the report (0 = ids/counts only). |
| `globalMissingPolicy` | `REPORT` | Policy for ids no pack knows that are absent from the current registry (`GLOBAL_MISSING`): `REPORT`, `REPLACE_WITH_FALLBACK`, or `ABORT_CHUNK`. Validated at compile time; an invalid value falls back to `REPORT`. |
| `globalMissingFallback` | `minecraft:barrier` | Marker block used only when `globalMissingPolicy = REPLACE_WITH_FALLBACK`; must be a currently registered block (validated at compile time). |
| `reportPath` | `logs/blockmigrator_migration_report.json` | Report destination. |
| `writeReportOnStop` | `true` | Write the report on server stop. |

## Adding a migration for another mod

1. Produce a mapping of `legacy id → modern id` (with confidence classes) for the version
   jump you need — the Chipped research in `ChippedIDMapping/` is the reference pipeline.
2. Generate a pack JSON (format v1). Only put ids you are confident about into `rules[]`;
   put everything ambiguous into `legacy_ids[]` so it is reported, not guessed.
3. Set `required_mods` to the modern mod's id and `strict: true`.
4. Place the pack in `config/blockmigrator/migrations/` (or bundle it in
   `src/main/resources/migrations/` if you are building your own BlockMigrator jar).
5. Start the server and confirm `/blockmigrator validate` is clean and
   `/blockmigrator list` shows the pack ACTIVE. Any invalid target rejects the pack — the
   server log tells you exactly which.
6. Back up the world, run it, watch the report.

## Development

* NeoForge 21.1.262 / Minecraft 1.21.1 / Java 21, ModDevGradle.
* `./gradlew test` — 152 unit tests (including expansion-pack coverage, sign text/glow,
  hanging-sign geometry, stop-sign variants, FramedBlocks material conversion and Nifty
  post palette merging, palette bit storage incl. vanilla-codec round trips,
  pack schema/compilation/validation, the bundled Chipped pack, N:1 repacking, and the
  global missing-block detection: all-namespace snapshot semantics, position-accurate
  occurrence counting, the existing policy abstraction, thread safety, and the JSON report).
* `./gradlew build` — produces `build/libs/blockmigrator-<version>.jar` with all packs
  bundled under `migrations/`. After checks pass, it also copies the current JAR to
  `../LATEST BUILT JARS/`, replacing older BlockMigrator JARs there. `./gradlew assemble`
  also updates that folder without running tests. Other mods' JARs are preserved.
* Importer/validators: `tools/import_chipped_production.py`, `tools/validate_chipped_pack.py`.
* Full engineering details: `IMPLEMENTATION_REPORT.md`.
