# One-time city cleanup — BlockMigrator 1.0.14

Keep the main overworld square X/Z **-1024 through 1023**, inclusive. This is exactly
regions -2, -1, 0 and 1 along each axis (16 region positions). The bounds are deliberately
fixed for this one-time tool. No partial chunks or region records are rewritten.

## Use

1. Finish the migration work and prepare a world copy. Install BlockMigrator 1.0.14
   in place of the older BlockMigrator jar. Keep the original 1.18.2 world archived.
2. Install and enable CrimeAdditions' city generation limit before the cleanup restart.
   This BlockMigrator feature does **not** prevent generation. A vanilla world border
   controls access but is insufficient to keep outside terrain empty.
3. With operator permission level 4 (or the server console), run
   `/blockmigrator cleanup preview`. Inspect `<world>/blockmigrator-cleanup/preview.txt`.
   Preview only lists saved outside files; it does not change region contents.
4. Run `/blockmigrator cleanup confirm`. This queues the operation. Stop/save normally,
   then restart. Before the first level/chunk loads, the mod rescans the saved files,
   copies every candidate to a unique backup, verifies SHA-256 hashes, writes the
   manifest and restoration instructions, then removes the originals.
   Files saved between preview and shutdown are included in this final scan.
5. The successful run leaves `COMPLETED.txt` and clears the request. It does not run
   again automatically. `/blockmigrator cleanup cancel` cancels a queued request
   before restart.

The scan only considers the main world root's `region`, `entities` and `poi` folders.
Outside `r.<regionX>.<regionZ>.mca` files and outside `c.<chunkX>.<chunkZ>.mcc` external
chunk files are backed up and removed together. Negative chunk coordinates use floor
division. Nether, End, custom dimensions/world2/world3, players, inventories, metadata,
datapacks and city files are untouched. All contents of outside regions, including
entities and block entities, are archived with those regions.

Backups are under `<world>/blockmigrator-cleanup/backup-<UUID>/`. They are raw copies:
outside files need not have been decoded or migrated first. Have free disk space for
the full affected-file size shown by preview. The backup is not a full world backup.

## Failure and restoration

Cleanup only executes at `ServerAboutToStartEvent`; there is no live chunk deletion.
Unknown MCA/MCC names, redirected directories, invalid requests or backup failures
abort startup. Once backup begins, the request is marked `running`. An interrupted
run will not automatically retry on the next launch. This is deliberate: filesystem
removal is not an atomic multi-file transaction.

Stop the server/game completely. Inspect the backup manifest and `RESTORE.txt`.
Restore the backed-up region/entities/poi files to their corresponding world folders
if any removal occurred. Preserve any subsequently created outside terrain first,
since restoring a whole region overwrites it. Once recovery is complete, remove
`blockmigrator-cleanup/request.txt`; then start again. Never clear an interrupted
request simply to bypass the startup error without checking what was removed.

## Vanilla border

Keep the existing border. For an exactly centered 2048-block-wide border, vanilla
commands are `/worldborder center 0 0` and `/worldborder set 2048`. The mod does not
change the border automatically. Before expansion, update both the generation bounds
and the border; already saved void chunks need controlled restoration/regeneration.
