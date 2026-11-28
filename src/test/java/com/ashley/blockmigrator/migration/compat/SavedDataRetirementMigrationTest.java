package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.TestSupport;
import net.minecraft.nbt.*;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.storage.DimensionDataStorage;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class SavedDataRetirementMigrationTest {
    @BeforeAll static void setup(){TestSupport.ensureBootstrapped();}
    @Test void backpackContentsAndLogsRetireWithoutChangingOtherSavedData() {
        var data=new CompoundTag();var contents=new ListTag();contents.add(new CompoundTag());data.put("backpackContents",contents);data.put("accessLogRecords",contents.copy());data.putInt("extra",7);
        var root=new CompoundTag();root.put("data",data);var before=root.copy();var out=SavedDataRetirementMigration.convert(root);
        assertTrue(out.getCompound("data").getList("backpackContents",10).isEmpty());assertTrue(out.getCompound("data").getList("accessLogRecords",10).isEmpty());assertEquals(7,out.getCompound("data").getInt("extra"));assertEquals(before,root);
    }
    @Test void allStorageDiskContentsAreRetiredAndUnrelatedSavedDataSurvives() {
        var data=new CompoundTag();var disks=new ListTag();var disk=new CompoundTag();disk.putString("uuid","original");var contents=new CompoundTag();contents.putLong("ic",3182689);disk.put("diskdata",contents);disks.add(disk);data.put("disklist",disks);data.putInt("unrelated",123);
        var root=new CompoundTag();root.put("data",data);var before=root.copy();var out=SavedDataRetirementMigration.convert(root);
        assertTrue(out.getCompound("data").getList("disklist",10).isEmpty());assertEquals(123,out.getCompound("data").getInt("unrelated"));assertEquals(before,root);assertEquals(out,SavedDataRetirementMigration.convert(out));
    }
    @Test void diskRemovalKeepsParallelAmountsUuidAndOriginalAndRejectsMalformedData() throws Exception {
        assertEquals(CompoundTag.class,DimensionDataStorage.class.getDeclaredMethod("readTagFromDisk",String.class,DataFixTypes.class,int.class).getReturnType());
        var data=new CompoundTag();var keys=new ListTag();
        for(String id:new String[]{"minecraft:diamond","simpleplanes:plane","minecraft:stone"}) {var key=new CompoundTag();key.putString("#c","ae2:i");key.putString("id",id);keys.add(key);}
        data.put("keys",keys);data.putLongArray("amts",new long[]{700,12,8000});data.putLong("ic",8712);
        var root=new CompoundTag();root.put("diskdata",data);root.putUUID("diskuuid",java.util.UUID.randomUUID());var original=root.copy();
        var out=SavedDataRetirementMigration.convert(root);var disk=out.getCompound("diskdata");
        assertEquals(2,disk.getList("keys",10).size());assertArrayEquals(new long[]{700,8000},disk.getLongArray("amts"));assertEquals(8700,disk.getLong("ic"));
        assertEquals(root.getUUID("diskuuid"),out.getUUID("diskuuid"));assertEquals(original,root);
        assertEquals(out,SavedDataRetirementMigration.convert(out));
        data.putLongArray("amts",new long[]{1});var malformed=root.copy();
        assertThrows(IllegalArgumentException.class,()->SavedDataRetirementMigration.convert(root));assertEquals(malformed,root);
    }
}
