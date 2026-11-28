package com.ashley.blockmigrator.mixin;

import com.ashley.blockmigrator.migration.compat.SavedDataRetirementMigration;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.storage.DimensionDataStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import net.minecraft.world.level.saveddata.SavedData;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(DimensionDataStorage.class)
public class DimensionDataStorageMixin {
    @Unique private final java.util.Set<String> blockmigrator$changedSavedData=java.util.concurrent.ConcurrentHashMap.newKeySet();
    @Inject(method="readTagFromDisk(Ljava/lang/String;Lnet/minecraft/util/datafix/DataFixTypes;I)Lnet/minecraft/nbt/CompoundTag;",at=@At("RETURN"),cancellable=true)
    private void blockmigrator$beforeSavedDataDecode(String name,DataFixTypes type,int version,CallbackInfoReturnable<CompoundTag> cir) {
        CompoundTag original=cir.getReturnValue();
        if(original!=null) {
            var migrated=SavedDataRetirementMigration.migrate(original);
            if(!migrated.equals(original))blockmigrator$changedSavedData.add(name);
            cir.setReturnValue(migrated);
        }
    }
    @Inject(method="get",at=@At("RETURN"))
    private void blockmigrator$persistConvertedSavedData(SavedData.Factory<?> factory,String name,
            CallbackInfoReturnable<SavedData> cir) {
        if(cir.getReturnValue()!=null && blockmigrator$changedSavedData.remove(name))cir.getReturnValue().setDirty();
    }
}
