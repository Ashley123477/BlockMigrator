package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.TestSupport;
import java.util.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class TemplateNpcMigrationTest {
    static FlashNpcBundle bundle;
    @BeforeAll static void setup() throws Exception { TestSupport.ensureBootstrapped(); bundle = FlashNpcBundle.bundled(); }
    static CompoundTag fixture() throws Exception {
        try (var input = TemplateNpcMigrationTest.class.getResourceAsStream("/template-npc/larry-record.nbt")) {
            return NbtIo.readCompressed(input, NbtAccounter.unlimitedHeap());
        }
    }
    static CompoundTag npc(CompoundTag template) { return template.getList("entities",10).getCompound(0).getCompound("nbt"); }

    @Test void actualTemplateUsesVerifiedNativeNpcAndRetainsItsExactOwnRecoveryRecord() throws Exception {
        var source = fixture(); var before = source.copy(); var upgraded = source.copy();
        var result = TemplateNpcMigration.prepare(source,upgraded,bundle.npcs::get);
        assertEquals(before,source); assertEquals(before,upgraded);
        var raw = npc(source); var converted = npc(result); var expected = bundle.npcs.get(raw.getUUID("UUID"));
        assertEquals(expected.getString("id"),converted.getString("id"));
        assertEquals(raw,FlashNpcBundle.source(converted));
        assertEquals(expected.getUUID("UUID"),converted.getUUID("UUID"));
        assertEquals(expected.get("TraderSold"),converted.get("TraderSold"));
        assertEquals(expected.get("HandItems"),converted.get("HandItems"));
        assertEquals(expected.get("Name"),converted.get("Name"));
        var marker=converted.getCompound("NeoForgeData").getCompound(FlashNpcMigration.MARKER);
        assertEquals(expected.getCompound("NeoForgeData").getCompound(FlashNpcMigration.MARKER).get("trades"),marker.get("trades"));
        for(String field:List.of("pos","blockPos"))
            assertEquals(source.getList("entities",10).getCompound(0).get(field),result.getList("entities",10).getCompound(0).get(field));
        assertEquals(result,TemplateNpcMigration.prepare(result,result,bundle.npcs::get));
    }
    @Test void semanticChangesAndUnknownIdentitiesRemainBlockers() throws Exception {
        for(String field:List.of("dialogue","texture","CustomName")) {
            var source=fixture(); npc(source).putString(field,"changed"); var before=source.copy();
            assertThrows(IllegalArgumentException.class,()->TemplateNpcMigration.prepare(source,source,bundle.npcs::get));
            assertEquals(before,source);
        }
        var unknown=fixture();npc(unknown).putUUID("UUID",UUID.randomUUID());
        assertThrows(IllegalArgumentException.class,()->TemplateNpcMigration.prepare(unknown,unknown,bundle.npcs::get));
        var attributes=fixture();npc(attributes).getList("Attributes",10).getCompound(0).putDouble("Base",123);
        assertThrows(IllegalArgumentException.class,()->TemplateNpcMigration.prepare(attributes,attributes,bundle.npcs::get));
        var cargo=fixture();npc(cargo).getList("HandItems",10).getCompound(0).putString("id","minecraft:diamond");
        assertThrows(IllegalArgumentException.class,()->TemplateNpcMigration.prepare(cargo,cargo,bundle.npcs::get));
    }
    @Test void onlyBaselineRadiationDifferencesAreAllowedAndArchived() throws Exception {
        var source=fixture();var radiation=new CompoundTag();radiation.putDouble("radiation",100);
        npc(source).getCompound("ForgeCaps").put("mekanism:radiation",radiation);
        assertThrows(IllegalArgumentException.class,()->TemplateNpcMigration.prepare(source,source,bundle.npcs::get));
        radiation.putDouble("radiation",0);
        var result=TemplateNpcMigration.prepare(source,source,bundle.npcs::get);
        assertEquals(npc(source),FlashNpcBundle.source(npc(result)));
    }
    @Test void vanillaUpgradeMustPreserveNpcIdentityAndRelativePosition() throws Exception {
        var source=fixture();var moved=source.copy();moved.getList("entities",10).getCompound(0).getList("pos",6).set(0,DoubleTag.valueOf(99));
        assertThrows(IllegalArgumentException.class,()->TemplateNpcMigration.prepare(source,moved,bundle.npcs::get));
        var renamed=source.copy();npc(renamed).putUUID("UUID",UUID.randomUUID());
        assertThrows(IllegalArgumentException.class,()->TemplateNpcMigration.prepare(source,renamed,bundle.npcs::get));
    }
}
