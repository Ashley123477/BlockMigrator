package com.ashley.blockmigrator.migration.compat;

import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;

/** Create 1.21 uses NeoForge's nested FluidTank codec, not Forge's old flat stack. */
final class CreateTankFluidMigration {
    private static final Set<String> TANKS=Set.of("create:fluid_tank","create:creative_fluid_tank");
    static boolean convert(CompoundTag tank) {
        return convert(tank,id->BuiltInRegistries.FLUID.containsKey(ResourceLocation.parse(id)));
    }
    static boolean convert(CompoundTag tank,Predicate<String> registered) {
        if(!TANKS.contains(tank.getString("id"))||!tank.contains("TankContent"))return false;
        if(!tank.contains("TankContent",Tag.TAG_COMPOUND))throw new IllegalArgumentException("Create TankContent is not a compound");
        var old=tank.getCompound("TankContent");
        if(!old.contains("FluidName"))return false; // Native/empty data must never be overwritten from an archive.
        if(!old.contains("FluidName",Tag.TAG_STRING)||!old.contains("Amount",Tag.TAG_ANY_NUMERIC))throw new IllegalArgumentException("Malformed legacy Create fluid stack");
        String id=old.getString("FluidName");long amount=old.getLong("Amount");
        if(ResourceLocation.tryParse(id)==null||amount<0||amount>Integer.MAX_VALUE)throw new IllegalArgumentException("Invalid legacy Create fluid identity/amount");
        var next=new CompoundTag();
        // Explicit user retirement of Car biodiesel; retain the original data in the audit archive.
        if(amount>0&&!id.equals("minecraft:empty")&&!id.equals("car:bio_diesel")) {
            if(!registered.test(id))throw new IllegalArgumentException("Unregistered legacy Create tank fluid "+id);
            var fluid=new CompoundTag();fluid.putString("id",id);fluid.putInt("amount",(int)amount);
            if(old.contains("Tag")) {
                if(!old.contains("Tag",Tag.TAG_COMPOUND))throw new IllegalArgumentException("Legacy Create fluid metadata is not a compound");
                if(!old.getCompound("Tag").isEmpty()) {
                    var components=new CompoundTag();components.put("minecraft:custom_data",old.getCompound("Tag").copy());fluid.put("components",components);
                }
            }
            next.put("Fluid",fluid);
        }
        if(!tank.contains("blockmigrator:legacyCreateTankContent"))tank.put("blockmigrator:legacyCreateTankContent",old.copy());
        tank.put("TankContent",next);return true;
    }
    static int convertChunk(CompoundTag chunk) {
        int changed=0;for(Tag raw:chunk.getList("block_entities",Tag.TAG_COMPOUND))if(convert((CompoundTag)raw))changed++;
        return changed;
    }
}
