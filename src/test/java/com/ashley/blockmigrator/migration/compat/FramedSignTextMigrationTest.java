package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.TestSupport;
import java.util.Map;
import java.util.Set;
import net.minecraft.nbt.*;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.entity.SignText;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class FramedSignTextMigrationTest {
    static final CompatibilitySnapshot SNAPSHOT=new CompatibilitySnapshot(Set.of("framedblocks:framed_sign"),
            Map.of("framedblocks:framed_sign","framedblocks:framed_sign","framedblocks:framed_wall_sign","framedblocks:framed_sign"),Map.of());
    @BeforeAll static void setup(){TestSupport.ensureBootstrapped();}
    static CompoundTag sign() {
        var e=CityPreservationTest.entity("framedblocks:framed_sign");
        e.putString("text0","{\"text\":\"City Station\",\"bold\":true,\"color\":\"gold\"}");
        e.putString("text1","\"Platform 2\"");e.putString("text2","");e.putString("text3","null");
        e.putString("color","white");e.putBoolean("glowingText",true);
        var camo=new CompoundTag();camo.putString("type","framedblocks:empty");e.put("camo",camo);return e;
    }
    @Test void wallAndStandingSignsDecodeWithInstalledVersionCodecAndKeepStyleGlowAndCamouflage() {
        for(String block:Set.of("framedblocks:framed_wall_sign","framedblocks:framed_sign")) {
            var e=sign();var original=e.copy();var chunk=CityPreservationTest.chunk(e,block);
            var result=AuxiliaryBlockEntityMigration.migrate(chunk,SNAPSHOT);assertEquals(1,result.signs(),result.warnings().toString());assertTrue(result.warnings().isEmpty());
            var out=CityPreservationTest.get(chunk);
            var front=SignText.DIRECT_CODEC.parse(NbtOps.INSTANCE,out.get("front_text")).getOrThrow();
            assertEquals("City Station",front.getMessage(0,false).getString());assertTrue(front.getMessage(0,false).getStyle().isBold());
            assertEquals("gold",front.getMessage(0,false).getStyle().getColor().serialize());
            assertEquals("Platform 2",front.getMessage(1,false).getString());assertEquals("",front.getMessage(2,false).getString());
            assertEquals(DyeColor.WHITE,front.getColor());assertTrue(front.hasGlowingText());
            var back=SignText.DIRECT_CODEC.parse(NbtOps.INSTANCE,out.get("back_text")).getOrThrow();assertEquals("",back.getMessage(0,false).getString());
            assertEquals(original.get("camo"),out.get("camo"));assertEquals(original.getString("text0"),out.getString("text0"));
            assertEquals(original,e);assertFalse(AuxiliaryBlockEntityMigration.migrate(chunk,SNAPSHOT).changed());
        }
    }
    @Test void existingModernSideIsAuthoritativeEvenWhenEmpty() {
        var e=sign();var modern=SignText.DIRECT_CODEC.encodeStart(NbtOps.INSTANCE,new SignText()).getOrThrow();e.put("front_text",modern.copy());
        var chunk=CityPreservationTest.chunk(e,"framedblocks:framed_sign");AuxiliaryBlockEntityMigration.migrate(chunk,SNAPSHOT);
        assertEquals(modern,CityPreservationTest.get(chunk).get("front_text"));
        var converted=CityPreservationTest.get(chunk).copy();assertFalse(AuxiliaryBlockEntityMigration.migrate(chunk,SNAPSHOT).changed());assertEquals(converted,CityPreservationTest.get(chunk));
    }
    @Test void absentModOrMismatchedBlockDoesNotTouchEntity() {
        var chunk=CityPreservationTest.chunk(sign(),"framedblocks:framed_sign");var before=chunk.copy();
        assertFalse(AuxiliaryBlockEntityMigration.migrate(chunk,new CompatibilitySnapshot(Set.of(),Map.of(),Map.of())).changed());assertEquals(before,chunk);
        chunk=CityPreservationTest.chunk(sign(),"minecraft:stone");before=chunk.copy();
        assertFalse(AuxiliaryBlockEntityMigration.migrate(chunk,SNAPSHOT).changed());assertEquals(before,chunk);
    }
    @Test void malformedLegacyTextIsReportedWithoutCommittingPartialText() {
        var e=sign();e.putString("text1","{broken");var chunk=CityPreservationTest.chunk(e,"framedblocks:framed_sign");var before=chunk.copy();
        var result=AuxiliaryBlockEntityMigration.migrate(chunk,SNAPSHOT);
        assertFalse(result.changed());assertEquals(1,result.warnings().size());assertEquals(before,chunk);
    }
}
