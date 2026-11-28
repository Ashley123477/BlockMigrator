# Supplementaries and missing-location output (1.0.4)

Notice-board book-and-quill items use `minecraft:writable_book`, not `written_book`.
The recursive block-entity inventory pass now converts legacy writable `tag.pages`
and filtered pages to `minecraft:writable_book_content`, preserving literal text and
newlines and updating the item count format. Signed-book handling is unchanged.
Modern book components take precedence; invalid legacy content is reported, not replaced.
This recovers surviving old data on import, not pages already discarded by a saved upgrade.

Placed Supplementaries sign posts use one `supplementaries:sign_post` block ID, with
oak/spruce/etc stored per arrow in entity data. They now map to `supplementaries:way_sign`.
The conversion preserves the mimic fence/post, upper/lower arrow activity, left/right,
yaw, wood type, text, filtered text, colour, glow and antique ink. Old combined TextHolder
fields become each arrow's new TextHolder with native component NBT. Item stacks containing
loose old sign-post items are outside this block conversion.

## Live location log

Each save receives `blockmigrator-missing-locations.log` in its world folder. The file
is append-only and written as chunks load, after migration but before vanilla decoding.
Rows include dimension, kind, missing ID and exact X/Y/Z. It includes every remaining
missing palette position, missing block-entity IDs and missing FramedBlocks materials,
plus all chunk-conversion warnings. Malformed sections are explicitly marked when
coordinates cannot be decoded. No coordinate sampling limit is applied.

Repeated loads can repeat rows. Existing log content is retained across restarts.
The file can grow large. It cannot observe unopened chunks or reconstruct blocks already
saved as air, and does not audit arbitrary item IDs, inventories or all mod-specific data.
Successful approximate replacements are mappings, not unresolved missing-block rows;
their targets are in the mapping audit files. The existing aggregate JSON report remains.

## Offline output

`tools/report_missing_locations.py` scans all dimensions' region files in the supplied
original copy, decodes every relevant palette position (including negative coordinates),
and records frame materials too. It uses unresolved IDs from the runtime report,
excluding those now covered by bundled mappings. This locates known missing IDs even
in chunks not represented in the runtime report's limited coordinate samples.

It cannot discover other unvisited IDs absent from that report: the new live log handles
them when loaded. Unsupported compression/read failures are listed in the summary JSON.
Outputs are under `reports/missing-blocks/`: TSV coordinates, text summary, JSON details.
All source-world access is read-only.

Build uses assemble without tests, as requested. Runtime and visual verification remain.
