Implement a permanent, configurable city terrain-generation limit in CrimeAdditions
for NeoForge 1.21.1. Inspect this project's instructions and actual Minecraft/NeoForge
generation code before choosing the hooks, then implement and build the feature.

Our city is in the main overworld. Its region-aligned bounds are X and Z -1024 through
1023 inclusive, i.e. minimum -1024, maximum exclusive 1024. We already use a vanilla
world border and want to retain it. A world border alone does not prevent terrain
generation, so do not treat border commands as the implementation.

BlockMigrator 1.0.14 now has a one-time cleanup feature. Operators preview and queue it
with `/blockmigrator cleanup preview` and `/blockmigrator cleanup confirm`. On the next
ServerAboutToStartEvent, before level/chunk load, it makes verified backups and removes
the main overworld's wholly outside region/entities/poi MCA files and external MCC
files. It does not change world generation. Your permanent generation limit must be
enabled before that cleanup restart so the removed terrain cannot generate again.

Requirements:

- Use a per-world server configuration with an enable flag, an explicit dimension ID
  defaulting to minecraft:overworld, and minimum/maximum-exclusive X/Z bounds defaulting
  to -1024/1024. Default the feature to disabled until configured for this city world.
  Validate chunk-aligned bounds and require a restart for changes. Keep registration
  stable when disabled. Do not affect Nether, End or custom dimensions/world2/world3.
- Inside the bounds, retain the existing seed, generator, biomes, terrain and structures.
  Existing city chunks and their contents must never be rewritten by this feature.
- Newly generated outside chunks must be empty void: no terrain, fluids, bedrock,
  structures, ores, vegetation or generation-spawned entities. Handle every relevant
  generation stage, including neighboring features/structures that can write across
  the boundary. Keep valid chunk status, lighting, biome and serialization data so
  loading, saving and restarting remain reliable. Do not generate complete terrain
  only to erase it afterward, or sweep existing loaded chunks destructively.
- Explain exactly how the chosen approach handles existing generator settings and
  compatibility with the installed pack's world-generation mods. If wrapping the
  generator, preserve/delegate its codecs and behavior correctly and verify existing
  worlds can load. Check startup ordering against BlockMigrator's pre-level cleanup.
- Mark generated void chunks with persistent, versioned provenance so future expansion
  can distinguish untouched generated void from chunks where players have built.
  Increasing bounds must not automatically erase or regenerate already saved chunks.
  Design a separate explicit, dry-run-first expansion workflow to restore archived
  terrain or regenerate only verified untouched void chunks. If reliable untouched
  detection is not implemented, fail closed and require a reviewed offline restoration
  plan. Never discard builds, entities or inventories based solely on an empty palette.
- The vanilla border stays independent. Document that expansion requires changing both
  the configured generation bounds and the border, and that saved void chunks do not
  grow terrain merely because the bounds changed. Do not change the border automatically.
- Add meaningful boundary/integration tests: chunks -64 and 63 are inside; -65 and 64
  are outside on both axes. Verify disabled behavior, other dimensions, structures and
  features near the edge, saved/reloaded void chunks, unchanged existing city chunks,
  and safe expansion behavior. Run the build and relevant tests. Report any in-game
  behavior that could not be exercised rather than claiming it passed.

Work in the CrimeAdditions source project. Do not modify our archived 1.18.2 world or
run cleanup against it. Provide the built jar and concise installation/configuration
instructions for the 1.21.1 pack. This generation feature must remain after the temporary
BlockMigrator mod is removed when world migration is complete.
