package com.ashley.blockmigrator.migration.compat;

import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class GeometryTransactionTest {
    @TempDir Path root;
    private void identity(GeometryTransaction txn)throws Exception {
        com.ashley.blockmigrator.TestSupport.ensureBootstrapped();var bundle=FlashNpcBundle.bundled();var source=FlashNpcBundle.source(bundle.npcs.values().iterator().next());
        Files.write(txn.world.resolve("uid.dat"),java.nio.ByteBuffer.allocate(16).putLong(source.getLong("WorldUUIDMost")).putLong(source.getLong("WorldUUIDLeast")).array());
        var level=new net.minecraft.nbt.CompoundTag();var data=new net.minecraft.nbt.CompoundTag();var generation=new net.minecraft.nbt.CompoundTag();generation.putLong("seed",bundle.manifest.get("worldSeed").getAsLong());data.put("WorldGenSettings",generation);level.put("Data",data);net.minecraft.nbt.NbtIo.writeCompressed(level,txn.world.resolve("level.dat"));
    }
    private GeometryTransaction staged()throws Exception {
        Path world=Files.createDirectory(root.resolve("world")),game=Files.createDirectory(root.resolve("game"));
        Path regions=Files.createDirectory(world.resolve("region"));var a=regions.resolve("r.0.0.mca");var b=regions.resolve("r.1.0.mca");
        Files.write(a,new byte[]{1,2,3});Files.write(b,new byte[]{4,5,6});
        var txn=new GeometryTransaction(world,game);var before=new LinkedHashMap<Path,byte[]>();before.put(a,Files.readAllBytes(a));before.put(b,Files.readAllBytes(b));
        var after=new LinkedHashMap<Path,byte[]>();after.put(a,new byte[]{7,8});after.put(b,new byte[]{9,10});
        txn.prepare("city-geometry-v1",after,before,Map.of("test","repaired"),true);return txn;
    }
    @Test void interruptedWriteResumesFromVerifiedStagesAndCanRollBackExactly()throws Exception {
        var txn=staged();assertThrows(java.io.IOException.class,()->txn.process(false,1));
        assertTrue(Files.exists(txn.world.resolve(GeometryTransaction.PENDING)));assertEquals("PREPARED",txn.readJournal().get("state").getAsString());
        assertEquals(1,txn.process(false,0));assertEquals("COMMITTED",txn.readJournal().get("state").getAsString());assertFalse(Files.exists(txn.world.resolve(GeometryTransaction.PENDING)));
        assertArrayEquals(new byte[]{7,8},Files.readAllBytes(txn.world.resolve("region/r.0.0.mca")));assertEquals(2,txn.process(true,0));
        assertArrayEquals(new byte[]{1,2,3},Files.readAllBytes(txn.world.resolve("region/r.0.0.mca")));assertArrayEquals(new byte[]{4,5,6},Files.readAllBytes(txn.world.resolve("region/r.1.0.mca")));
    }
    @Test void changedDestinationFailsBeforeAnyOtherWrites()throws Exception {
        var txn=staged();Files.write(txn.world.resolve("region/r.1.0.mca"),new byte[]{42});assertThrows(java.io.IOException.class,()->txn.process(false,0));
        assertArrayEquals(new byte[]{1,2,3},Files.readAllBytes(txn.world.resolve("region/r.0.0.mca")));
    }
    @Test void corruptBackupFailsBeforeAnyDestinationWrites()throws Exception {
        var txn=staged();Files.write(txn.control.resolve("before/0.bin"),new byte[]{42});assertThrows(java.io.IOException.class,()->txn.process(false,0));
        assertArrayEquals(new byte[]{1,2,3},Files.readAllBytes(txn.world.resolve("region/r.0.0.mca")));assertArrayEquals(new byte[]{4,5,6},Files.readAllBytes(txn.world.resolve("region/r.1.0.mca")));
    }
    @Test void completedStartupNeverReappliesAndClearsOnlyItsOwnedStaleMarker()throws Exception {
        var txn=staged();identity(txn);txn.process(false,0);Files.write(txn.world.resolve("region/r.0.0.mca"),new byte[]{42});
        Files.writeString(txn.world.resolve(GeometryTransaction.PENDING),GeometryTransaction.markerText(txn.readJournal()));
        GeometryStartup.run(txn.world,txn.game,0);assertFalse(Files.exists(txn.world.resolve(GeometryTransaction.PENDING)));assertArrayEquals(new byte[]{42},Files.readAllBytes(txn.world.resolve("region/r.0.0.mca")));
        Files.writeString(txn.world.resolve(GeometryTransaction.PENDING),"different owner");assertThrows(java.io.IOException.class,()->GeometryStartup.run(txn.world,txn.game,0));assertEquals("different owner",Files.readString(txn.world.resolve(GeometryTransaction.PENDING)));
    }
    @Test void startupResumesAnInterruptedRollbackInTheRollbackDirection()throws Exception {
        var txn=staged();identity(txn);txn.process(false,0);assertThrows(java.io.IOException.class,()->txn.process(true,1));
        GeometryStartup.run(txn.world,txn.game,0);assertEquals("ROLLED_BACK",txn.readJournal().get("state").getAsString());
        assertArrayEquals(new byte[]{1,2,3},Files.readAllBytes(txn.world.resolve("region/r.0.0.mca")));assertArrayEquals(new byte[]{4,5,6},Files.readAllBytes(txn.world.resolve("region/r.1.0.mca")));
    }
    @Test void disabledMigrationCannotLoadAnInterruptedRepair()throws Exception {
        var txn=staged();identity(txn);assertThrows(java.io.IOException.class,()->GeometryStartup.run(txn.world,txn.game,0,false));
        assertArrayEquals(new byte[]{1,2,3},Files.readAllBytes(txn.world.resolve("region/r.0.0.mca")));
    }
}
