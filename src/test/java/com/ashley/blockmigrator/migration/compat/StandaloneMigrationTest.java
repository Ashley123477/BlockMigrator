package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.TestSupport;
import java.util.Optional;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.chunk.storage.EntityStorage;
import net.minecraft.world.level.storage.PlayerDataStorage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.*;
import static org.junit.jupiter.api.Assertions.*;

class StandaloneMigrationTest {
    @Test void retiredGunProjectilesAreRemovedAndOtherEntitiesStay() {
        var list=new ListTag();list.add(CityPreservationTest.entity("cgm:projectile"));list.add(CityPreservationTest.entity("additionalguns:bullet"));
        var pig=CityPreservationTest.entity("minecraft:pig");list.add(pig);var before=list.copy();
        var out=StandaloneMigration.entities(list,false,id->true);assertEquals(1,out.size());assertEquals(pig,out.getCompound(0));assertEquals(before,list);
    }
    @Test void fancyFramesBecomeQuarkGlassFramesWithItemFacingRotationAndIdentity() {
        var frame=CityPreservationTest.entity("tconstruct:fancy_item_frame");
        frame.putUUID("UUID",java.util.UUID.randomUUID());frame.putByte("Facing",(byte)3);frame.putByte("ItemRotation",(byte)5);
        frame.putInt("Variant",4);frame.putBoolean("Fixed",true);frame.putFloat("ItemDropChance",0.25f);
        frame.put("Item",CityPreservationTest.item("minecraft:diamond",1,0));
        var entities=new ListTag();entities.add(frame);var before=entities.copy();
        var out=StandaloneMigration.entities(entities,false,id->true).getCompound(0);
        assertEquals("quark:glass_frame",out.getString("id"));assertEquals(frame.getUUID("UUID"),out.getUUID("UUID"));
        assertEquals(3,out.getByte("Facing"));assertEquals(5,out.getByte("ItemRotation"));assertTrue(out.getBoolean("Fixed"));
        assertEquals(0.25f,out.getFloat("ItemDropChance"));assertFalse(out.getBoolean("isShiny"));
        assertEquals(1,out.getCompound("Item").getInt("count"));assertEquals(before,entities);
        var expectedMissing=before.copy();expectedMissing.getCompound(0).put("Item",TradingPostMigration.item(frame.getCompound("Item")));expectedMissing.getCompound(0).getCompound("Item").putInt("Slot",0);
        var missing=StandaloneMigration.entities(entities,false,id->false);assertEquals(expectedMissing,missing);
        var modern=new ListTag();modern.add(out);assertEquals(modern,StandaloneMigration.entities(modern,false,id->true));
    }
    @Test void allSimplePlanesItemsVehiclesAndRootVehiclesAreRemovedKeepingOtherPassengers() {
        var plane=CityPreservationTest.entity("simpleplanes:plane");var passengers=new ListTag();var pig=CityPreservationTest.entity("minecraft:pig");passengers.add(pig);plane.put("Passengers",passengers);
        var list=new ListTag();list.add(plane);var before=list.copy();
        assertEquals(pig,StandaloneMigration.entities(list,false,id->true).getCompound(0));assertEquals(before,list);
        var player=CityPreservationTest.entity("minecraft:player");var inv=new ListTag();
        inv.add(CityPreservationTest.item("simpleplanes:large_plane",2,3));inv.add(CityPreservationTest.item("minecraft:diamond",7,12));player.put("Inventory",inv);
        var vehicle=new net.minecraft.nbt.CompoundTag();vehicle.put("Entity",plane);player.put("RootVehicle",vehicle);
        var out=StandaloneMigration.items(player,false);assertFalse(out.contains("RootVehicle"));
        var kept=out.getList("Inventory",10);assertEquals(1,kept.size());assertEquals(12,kept.getCompound(0).getByte("Slot"));
        assertEquals(7,kept.getCompound(0).getInt("count"));
    }
    @BeforeAll static void setup(){TestSupport.ensureBootstrapped();}
    @Test void retiredVehiclesKeepUnrelatedPassengersAndOriginalInput() {
        var car=CityPreservationTest.entity("car:car");var passengers=new ListTag();
        var pig=CityPreservationTest.entity("minecraft:pig");passengers.add(pig);car.put("Passengers",passengers);
        var entities=new ListTag();entities.add(car);var original=entities.copy();
        var migrated=StandaloneMigration.entities(entities,true);
        assertEquals(1,migrated.size());assertEquals(pig,migrated.getCompound(0));assertEquals(original,entities);
        assertEquals(original,StandaloneMigration.entities(entities,false));
    }
    @Test void playerItemsRemoveOnlyCarStacksAndKeepSlotNumbers() {
        var player=CityPreservationTest.entity("minecraft:player");var inventory=new ListTag();
        inventory.add(CityPreservationTest.item("car:key",2,3));var diamond=CityPreservationTest.item("minecraft:diamond",5,8);inventory.add(diamond);
        player.put("Inventory",inventory);
        var rootVehicle=new net.minecraft.nbt.CompoundTag();rootVehicle.put("Entity",CityPreservationTest.entity("car:car"));player.put("RootVehicle",rootVehicle);
        var original=player.copy();
        var migrated=StandaloneMigration.items(player,true);
        var modernDiamond=TradingPostMigration.item(diamond);modernDiamond.putInt("Slot",8);
        assertEquals(1,migrated.getList("Inventory",10).size());assertEquals(modernDiamond,migrated.getList("Inventory",10).getCompound(0));assertEquals(original,player);
        assertFalse(migrated.contains("RootVehicle"));
        var expected=original.copy();InventoryItemStackMigration.migrate(expected);assertEquals(expected,StandaloneMigration.items(player,false));
    }
    @Test void preDecodeMixinTargetsExistInExactMinecraftDependency() throws Exception {
        assertEquals(Optional.class,PlayerDataStorage.class.getDeclaredMethod("load",Player.class,String.class).getReturnType());
        int[] calls={0};var found=new java.util.ArrayList<String>();
        try(var in=EntityStorage.class.getResourceAsStream("EntityStorage.class")) {
            assertNotNull(in);
            new ClassReader(in).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override public MethodVisitor visitMethod(int access,String name,String descriptor,String signature,String[] exceptions) {
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override public void visitMethodInsn(int opcode,String owner,String name,String descriptor,boolean itf) {
                            if(owner.equals("net/minecraft/world/entity/EntityType"))found.add(name+descriptor);
                            if(owner.equals("net/minecraft/world/entity/EntityType")&&name.equals("loadEntitiesRecursive")
                                    &&descriptor.equals("(Ljava/util/List;Lnet/minecraft/world/level/Level;)Ljava/util/stream/Stream;"))calls[0]++;
                        }
                    };
                }
            },0);
        }
        assertEquals(1,calls[0],found.toString());
    }
}
