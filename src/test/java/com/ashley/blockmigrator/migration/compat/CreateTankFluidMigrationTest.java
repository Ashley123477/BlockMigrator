package com.ashley.blockmigrator.migration.compat;

import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CreateTankFluidMigrationTest {
    static CompoundTag tank(String type,String fluid,int amount) {
        var tank=new CompoundTag();tank.putString("id",type);tank.putInt("Size",2);tank.putInt("Height",3);
        var controller=new CompoundTag();controller.putInt("X",-12);controller.putInt("Y",80);controller.putInt("Z",34);tank.put("Controller",controller);
        var content=new CompoundTag();content.putString("FluidName",fluid);content.putInt("Amount",amount);tank.put("TankContent",content);return tank;
    }
    @Test void normalAndCreativeKeepFluidAmountMetadataAndController() {
        for(String type:new String[]{"create:fluid_tank","create:creative_fluid_tank"}) {
            var tank=tank(type,"minecraft:water",12345);var meta=new CompoundTag();meta.putString("note","preserved");tank.getCompound("TankContent").put("Tag",meta);var before=tank.copy();
            assertTrue(CreateTankFluidMigration.convert(tank,id->id.equals("minecraft:water")));
            var fluid=tank.getCompound("TankContent").getCompound("Fluid");assertEquals("minecraft:water",fluid.getString("id"));assertEquals(12345,fluid.getInt("amount"));
            assertEquals(meta,fluid.getCompound("components").getCompound("minecraft:custom_data"));
            assertEquals(before.get("Controller"),tank.get("Controller"));assertEquals(2,tank.getInt("Size"));assertEquals(3,tank.getInt("Height"));
            assertEquals(before.get("TankContent"),tank.get("blockmigrator:legacyCreateTankContent"));var once=tank.copy();assertFalse(CreateTankFluidMigration.convert(tank,id->true));assertEquals(once,tank);
        }
    }
    @Test void approvedBiodieselRetirementIsArchivedAndNeverRepopulatesEmptyTank() {
        var tank=tank("create:creative_fluid_tank","car:bio_diesel",4000);var old=tank.get("TankContent").copy();
        assertTrue(CreateTankFluidMigration.convert(tank,id->false));assertTrue(tank.getCompound("TankContent").isEmpty());assertEquals(old,tank.get("blockmigrator:legacyCreateTankContent"));
        assertFalse(CreateTankFluidMigration.convert(tank,id->true));assertTrue(tank.getCompound("TankContent").isEmpty());
    }
    @Test void unknownOrMalformedFluidFailsWithoutChangingSource() {
        var tank=tank("create:fluid_tank","missing:fluid",1000);var before=tank.copy();assertThrows(IllegalArgumentException.class,()->CreateTankFluidMigration.convert(tank,id->false));assertEquals(before,tank);
        tank.getCompound("TankContent").putInt("Amount",-1);before=tank.copy();assertThrows(IllegalArgumentException.class,()->CreateTankFluidMigration.convert(tank,id->true));assertEquals(before,tank);
    }
    @Test void unrelatedAndAlreadyNativeTanksStayUnchanged() {
        var unrelated=tank("other:tank","minecraft:water",1000);var before=unrelated.copy();assertFalse(CreateTankFluidMigration.convert(unrelated,id->true));assertEquals(before,unrelated);
        var nativeTank=tank("create:fluid_tank","minecraft:water",1000);var content=new CompoundTag();var fluid=new CompoundTag();fluid.putString("id","minecraft:lava");fluid.putInt("amount",500);content.put("Fluid",fluid);nativeTank.put("TankContent",content);before=nativeTank.copy();assertFalse(CreateTankFluidMigration.convert(nativeTank,id->true));assertEquals(before,nativeTank);
    }
}
