package com.ashley.blockmigrator.migration.pack;

import com.ashley.blockmigrator.BlockMigrator;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;

/** Only the five byte-exact obsolete overrides audited and approved on 2026-10-15. */
final class KnownOverrideUpdates {
    private KnownOverrideUpdates() {}

    private static final Map<String, Set<String>> OBSOLETE_SHA256 = Map.of(
            "approved_car_retirements.json", Set.of("F1433EE4E00E0BA4080DD9A93EC809724724CFD574F0DBE5BAC637823C0BB42B"),
            "city_framed_inner_prism.json", Set.of("5BB7590D28230193DF9D820C54202079D903F9D9FAAD7A010026436D43938EAD"),
            "createdeco_1_18_to_1_21.json", Set.of("53DA08673DBBDF211809BFF0E8B37F42723CE85730442547B51AAAAA841DE8DA"),
            "fantasyfurniture_1_18_to_1_21.json", Set.of(
                    "81AA376F346E11E08633326C94100BFEC32340A442AAF0DF07C58A3D3675070C",
                    "332D3AE5BE06B030FCC6F330A9EF07937708B88C6E7E8548045D0F2D23401969",
                    "568F295A39DBA0EE674B370F2BA649CA35E073A915F834638A485523679B2040",
                    "2E42C4A24DA1CE70C3AD689C394223146C6EF34F4DCFB96121D456FC64C94064"),
            "neoncraft2_to_neoncraft.json", Set.of("730BBA5D6D8E00CC880762C553FFA80068EEF6D7B7C0816F46468551470BAABE")
    );

    record Replacement(String json, String source) {}

    static Replacement resolve(Path file, byte[] contents) throws IOException {
        Set<String> expected = OBSOLETE_SHA256.get(file.getFileName().toString());
        if (expected == null) return null;
        String actual;
        try {
            actual = HexFormat.of().withUpperCase().formatHex(MessageDigest.getInstance("SHA-256").digest(contents));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
        // Custom edits, unknown old variants and already-modern overrides keep normal precedence.
        if (!expected.contains(actual)) return null;
        String resource = "/migrations/" + file.getFileName();
        try (var stream = KnownOverrideUpdates.class.getResourceAsStream(resource)) {
            if (stream == null) throw new IOException("Approved replacement missing: " + resource);
            String json = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            BlockMigrator.LOGGER.info("[BlockMigrator] Using updated bundled rules for approved obsolete override {} "
                    + "(exact SHA-256 matched). External file retained; use migration-preparation bundle to replace it on disk.", file);
            return new Replacement(json, "approved bundled update for " + file);
        }
    }
}
