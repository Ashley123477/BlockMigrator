package com.ashley.blockmigrator.cleanup;

import java.nio.file.*;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class CityCleanupTest {
    @TempDir Path world;

    private Path file(String path, String data) throws IOException {
        Path result = world.resolve(path);
        Files.createDirectories(result.getParent());
        Files.writeString(result, data);
        return result;
    }

    @Test void regionBoundaryIncludesAllSixteenCityRegions() {
        for (int x = -2; x <= 1; x++) for (int z = -2; z <= 1; z++)
            assertFalse(CityCleanup.outsideRegion(x, z));
        assertTrue(CityCleanup.outsideRegion(-3, 0));
        assertTrue(CityCleanup.outsideRegion(2, 0));
        assertTrue(CityCleanup.outsideRegion(0, -3));
        assertTrue(CityCleanup.outsideRegion(0, 2));
    }

    @Test void externalChunkCoordinatesUseFloorDivisionAtNegativeBoundary() throws Exception {
        file("region/c.-64.0.mcc", "keep negative");
        file("region/c.63.0.mcc", "keep positive");
        file("region/c.-65.0.mcc", "remove negative");
        file("region/c.64.0.mcc", "remove positive");
        assertEquals(java.util.List.of(Path.of("region/c.-65.0.mcc"), Path.of("region/c.64.0.mcc")),
                CityCleanup.scan(world).files());
    }

    @Test void previewAndQueueNeverAlterWorldFiles() throws Exception {
        Path outside = file("region/r.2.0.mca", "outside");
        assertThrows(IOException.class, () -> CityCleanup.queue(world));
        assertEquals(1, CityCleanup.preview(world).files().size());
        assertTrue(CityCleanup.runPending(world).isEmpty());
        CityCleanup.queue(world);
        assertEquals("outside", Files.readString(outside));
        CityCleanup.cancel(world);
        assertTrue(CityCleanup.runPending(world).isEmpty());
        assertEquals("outside", Files.readString(outside));
    }

    @Test void cleanupBacksUpAllThreeStoresAndPreservesCityOtherDimensionsAndPlayers() throws Exception {
        var retained = java.util.List.of("region/r.-2.1.mca", "region/r.-1.1.mca", "region/r.0.1.mca",
                "entities/r.1.-2.mca", "poi/r.-2.-2.mca", "DIM-1/region/r.2.0.mca",
                "dimensions/multiworld/world2/region/r.2.0.mca", "playerdata/player.dat", "level.dat");
        for (String path : retained) file(path, "retained:" + path);
        var removed = java.util.List.of("region/r.-3.0.mca", "entities/r.2.0.mca", "poi/r.0.2.mca",
                "region/c.64.0.mcc", "entities/c.-65.0.mcc", "poi/c.0.64.mcc");
        for (String path : removed) file(path, "archived:" + path);
        CityCleanup.preview(world);
        CityCleanup.queue(world);
        Path backup = CityCleanup.runPending(world).orElseThrow();
        for (String path : removed) {
            assertFalse(Files.exists(world.resolve(path)));
            assertEquals("archived:" + path, Files.readString(backup.resolve(path)));
            assertTrue(Files.readString(backup.resolve("manifest.tsv")).contains(Path.of(path).toString()));
        }
        for (String path : retained) assertEquals("retained:" + path, Files.readString(world.resolve(path)));
        assertTrue(Files.exists(backup.resolve("COMPLETED.txt")));
        assertTrue(CityCleanup.runPending(world).isEmpty());
        assertFalse(Files.exists(world.resolve("blockmigrator-cleanup/request.txt")));
    }

    @Test void finalScanIncludesOutsideFilesSavedAfterPreview() throws Exception {
        CityCleanup.preview(world);
        CityCleanup.queue(world);
        file("region/r.3.0.mca", "saved during shutdown");
        Path backup = CityCleanup.runPending(world).orElseThrow();
        assertEquals("saved during shutdown", Files.readString(backup.resolve("region/r.3.0.mca")));
        assertFalse(Files.exists(world.resolve("region/r.3.0.mca")));
    }

    @Test void malformedRegionFailsBeforeAnyDeletion() throws Exception {
        Path outside = file("region/r.2.0.mca", "preserve");
        CityCleanup.preview(world);
        CityCleanup.queue(world);
        file("poi/r.invalid.mca", "invalid");
        assertThrows(IOException.class, () -> CityCleanup.runPending(world));
        assertEquals("preserve", Files.readString(outside));
    }

    @Test void interruptedCleanupCannotRetryOrCancelSilently() throws Exception {
        Path outside = file("region/r.2.0.mca", "preserve");
        file("blockmigrator-cleanup/request.txt", "city-cleanup-v1\nrunning\n");
        assertThrows(IOException.class, () -> CityCleanup.runPending(world));
        assertThrows(IOException.class, () -> CityCleanup.cancel(world));
        assertThrows(IOException.class, () -> CityCleanup.preview(world));
        assertEquals("preserve", Files.readString(outside));
    }

    @Test void noRequestDoesNothingAndUnknownRequestFailsClosed() throws Exception {
        assertTrue(CityCleanup.runPending(world).isEmpty());
        assertFalse(Files.exists(world.resolve("blockmigrator-cleanup")));
        file("blockmigrator-cleanup/request.txt", "typo");
        assertThrows(IOException.class, () -> CityCleanup.runPending(world));
    }
}
