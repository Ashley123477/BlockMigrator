# Chipped recovery pack (1.0.2)

The original production pack intentionally left 2,019 block IDs report-only. They were
reported but still decoded as missing blocks. The new, separately named
`chipped_legacy_recovery_1_18_to_1_21` pack automatically replaces 2,018 of them;
`chipped:cobblestone_7` is already covered by the earlier rough-cobblestone pack.
The separate pack ID works alongside existing seeded config files.

`chipped:cyan_terracotta_14` (Channeled Cyan Terracotta) now becomes
`chipped:cyan_terracotta_pillar`, chosen by texture similarity within the cyan terracotta
family. This is an approximation, not a claim that the removed design is identical.

Selection across the recovery pack:

* 341 recorded migration targets previously held for spot checking.
* 82 recorded exact-texture lineage or merged-duplicate targets.
* 119 matching display names within the material family.
* 1 renamed workbench.
* 1,396 approximate matches scored by pixel and edge differences between textures,
  constrained to the original material family (including dye colour and glass/pane shape).
* 79 closest same-material display names where original texture assets could not be resolved.

All rules are marked as allowing visual changes. Automatic compatible property preservation
still applies, including when Chipped states are used as FramedBlocks materials.
The generator checks the supplied Chipped 2.0.1 and 4.0.2 assets; every target belongs to
the installed modern Chipped jar. Every old Chipped blockstate asset is now mapped or
still exists, and all unresolved Chipped IDs in the supplied migration report are covered.
This is an asset/report audit, not an in-game verification of every substitute.

Detailed choices: [recovery audit](../tools/import/chipped_recovery_audit.json).
Reproduction: `tools/generate_chipped_recovery.py` (local mod jars, Pillow and NumPy).

The report also contained 54 IDs from other mods with no JSON replacement. They are saved
in [remaining missing report](../tools/import/remaining_missing_report.json), including
Thermal, Dustrial Decor, Tinkers' Construct, CFM and Calemi's Economy. Some may need
block-entity conversion or context-specific substitutes; this Chipped pack does not change them.

Build 1.0.2 uses `assemble` without running tests, following the user's instruction.
Use a fresh original-world copy: this cannot reconstruct blocks already saved as air.
