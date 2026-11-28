# 1.0.1 fixes awaiting build and tests

Source changes prepared after inspecting the 2026-09-27 client log and the cabinet at
333,88,474. No updated jar has been built yet: automatic approval review for Java
inspection failed because the account usage limit was reached. The existing 1.0.0 jar
does not contain these changes.

* Create Deco: `minecraft:iron_bars_overlay` was an invalid target which caused the entire
  strict pack to be rejected. Generator corrected to `minecraft:iron_bars`. Loader also
  repairs that exact shipped v1 typo in memory in already-seeded external packs, preserving
  other custom mappings. Added a real vanilla-registry target check.
* Door halves: generated integer/boolean block-state properties must use StringTag,
  not numeric NBT. Corrected target metadata and transform serialization. Keep both door
  cells: lower index "0" renders the full door; upper index "1" is invisible according
  to Fantasy Furniture's component bytecode. Added vanilla-codec regression checks.
* Written books in modded chunk containers: recursively converts surviving legacy
  title/author/pages/filtering/generation/resolved tags into written_book_content and
  count. Modern content takes precedence. The modern book codec validates before commit;
  invalid books remain unchanged and warn. Whole-chunk aborts precede this conversion.
  Player files and loose item entities are outside this pass.

The current `world` cabinet contains a bare written book without metadata. The same
cabinet in `world copy this` retains legacy title "Cocaine Laws", author "Ashley1", and
an empty page list. Empty pages cannot be reconstructed from that copy. The original
server world read requires filesystem approval and was unavailable in this turn.

Next: run the full Gradle build/tests with approval available, fix any failures, inspect
the 1.0.1 jar, and test on a fresh copy before replacing the distributed jar. Do not claim
the previous 152 passing tests validate these new changes. No world files were edited.
