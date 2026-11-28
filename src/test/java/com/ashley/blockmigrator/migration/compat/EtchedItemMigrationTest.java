package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.TestSupport;
import com.google.gson.JsonParser;
import java.io.*;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.ComponentSerialization;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class EtchedItemMigrationTest {
    @BeforeAll static void boot(){TestSupport.ensureBootstrapped();}
    static CompoundTag disc(String url) {
        CompoundTag item=new CompoundTag();item.putString("id","etched:etched_music_disc");item.putByte("Count",(byte)1);item.putByte("Slot",(byte)4);
        CompoundTag tag=new CompoundTag(),music=new CompoundTag();music.putString("Url",url);music.putString("Author","Unchanged artist");music.putString("Title","{\"text\":\"Unchanged title\",\"color\":\"gold\"}");tag.put("Music",music);
        tag.putInt("DiscColor",5329233);tag.putInt("Pattern",5);CompoundTag colors=new CompoundTag();colors.putInt("Primary",0x123456);colors.putInt("Secondary",0xabcdef);tag.put("LabelColor",colors);tag.putString("UnknownCustom","preserve me");item.put("tag",tag);return item;
    }
    static List<String> urls(Tag raw) {
        List<String> out=new ArrayList<>();
        if(raw instanceof CompoundTag c) {
            if(c.contains("Url",Tag.TAG_STRING))out.add(c.getString("Url"));
            for(String k:c.getAllKeys())if(!SavedPayloadClassification.archived(k))out.addAll(urls(c.get(k)));
        }else if(raw instanceof ListTag l)for(Tag t:l)out.addAll(urls(t));return out;
    }
    @Test void legacyAndAlreadyDfuStacksUseNativeComponentsWithoutLosingMetadata() {
        var source=disc("https://soundcloud.com/7obu/candyland?si=old");var before=source.copy();
        var converted=EtchedItemMigration.convert(source,id->true,0);
        assertEquals(before,source);assertEquals(1,converted.getInt("count"));assertEquals(source.get("Slot"),converted.get("Slot"));
        var components=converted.getCompound("components");
        var track=components.getList("etched:music",10).getCompound(0);
        assertEquals("https://audio.ckorganizedcrime.com/audio/tobucandyland.ogg",track.getString("Url"));assertEquals("Unchanged artist",track.getString("Author"));
        assertEquals("Unchanged title",ComponentSerialization.CODEC.parse(NbtOps.INSTANCE,track.get("Title")).getOrThrow().getString());
        var appearance=components.getCompound("etched:disc_appearance");assertEquals("gold",appearance.getString("pattern"));assertEquals(0xabcdef,appearance.getInt("labelSecondaryColor"));
        assertEquals("preserve me",components.getCompound("minecraft:custom_data").getString("UnknownCustom"));
        assertEquals(converted,EtchedItemMigration.convert(converted,id->true,0));
        var dfu=new CompoundTag();dfu.putString("id",source.getString("id"));dfu.putInt("count",1);dfu.put("Slot",source.get("Slot").copy());
        var cmp=new CompoundTag();cmp.put("minecraft:custom_data",source.getCompound("tag").copy());dfu.put("components",cmp);
        assertEquals(converted,EtchedItemMigration.convert(dfu,id->true,0));
    }
    @Test void conflictingCoverTrackIsNotMistakenForFirefliesAndAlbumsKeepTheirRecords() {
        var album=new CompoundTag();album.putString("id","etched:album_cover");album.putByte("Count",(byte)1);
        var legacy=new CompoundTag();var records=new ListTag();records.add(disc("https://soundcloud.com/owlcityofficial/fireflies?si=1"));records.add(new CompoundTag());legacy.put("Records",records);
        legacy.put("CoverRecord",disc("https://soundcloud.com/owlcityofficial/the-bird-and-the-worm?si=2"));album.put("tag",legacy);
        var out=EtchedItemMigration.convert(album,id->true,0).getCompound("components").getCompound("etched:album_cover");
        assertEquals(2,out.getList("items",10).size());assertTrue(out.getList("items",10).getCompound(1).isEmpty());
        assertEquals(List.of("https://audio.ckorganizedcrime.com/audio/fireflies.ogg"),urls(out.getList("items",10).getCompound(0)));
        assertEquals(List.of("https://soundcloud.com/owlcityofficial/the-bird-and-the-worm?si=2"),urls(out.getCompound("coverStack")));
        assertFalse(out.getList("items",10).getCompound(0).contains("Slot"));
    }
    @Test void unknownUrlsAndModernAppearanceArePreserved() {
        var source=disc("https://example.invalid/unselected.ogg");var first=EtchedItemMigration.convert(source,id->true,0);
        assertEquals(List.of("https://example.invalid/unselected.ogg"),urls(first));
        var appearance=first.getCompound("components").getCompound("etched:disc_appearance");appearance.putString("pattern","eye");appearance.putInt("discColor",9);
        var second=EtchedItemMigration.convert(first,id->true,0);assertEquals(appearance,second.getCompound("components").get("etched:disc_appearance"));
    }
    @Test void malformedAlbumOrTrackIsPreservedInsteadOfPartiallyMutated() {
        var bad=disc("https://soundcloud.com/7obu/candyland");bad.getCompound("tag").putInt("Pattern",99);var before=bad.copy();
        var outcome=EtchedItemMigration.migrate(bad,id->true,true);assertEquals(0,outcome.changed());assertFalse(outcome.warnings().isEmpty());assertEquals(before,bad);
    }
    @Test void absenceOfEtchedAndArchivedCopiesDoNotCauseRewrites() {
        var root=new CompoundTag();root.put("Item",disc("https://soundcloud.com/7obu/candyland"));root.put("blockmigrator:legacy_disc",disc("https://soundcloud.com/7obu/candyland"));var before=root.copy();
        assertEquals(0,EtchedItemMigration.migrate(root,id->true,false).changed());assertEquals(before,root);
        EtchedItemMigration.migrate(root,id->true,true);assertEquals(before.get("blockmigrator:legacy_disc"),root.get("blockmigrator:legacy_disc"));assertNotEquals(before.get("Item"),root.get("Item"));
    }
    @Test void removalRequiresMatchingDimensionHolderPositionAndTrack() {
        var chunk=new CompoundTag();var entities=new ListTag();var jukebox=new CompoundTag();jukebox.putString("id","etched:album_jukebox");jukebox.putInt("x",-523);jukebox.putInt("y",104);jukebox.putInt("z",-614);
        var items=new ListTag();items.add(disc("https://soundcloud.com/user-415241732/cave-sounds?si=1"));items.add(disc("https://example.invalid/other.ogg"));jukebox.put("Items",items);entities.add(jukebox);chunk.put("block_entities",entities);
        var before=chunk.copy();assertFalse(EtchedItemMigration.removeCaveDisc(chunk,"minecraft:the_nether"));assertEquals(before,chunk);
        assertTrue(EtchedItemMigration.removeCaveDisc(chunk,"minecraft:overworld"));assertEquals(1,jukebox.getList("Items",10).size());assertEquals("etched:album_jukebox",jukebox.getString("id"));
        assertFalse(EtchedItemMigration.removeCaveDisc(chunk,"minecraft:overworld"));
    }
    @Test void everyExactSourceChunkPassesAndSecondRunIsUnchanged() throws Exception {
        var manifest=JsonParser.parseReader(new InputStreamReader(getClass().getResourceAsStream("/etched-batch/manifest.json"))).getAsJsonArray();
        int replacements=0,removed=0,safeAlbums=0;
        for(var entry:manifest) {
            String name=entry.getAsJsonObject().get("fixture").getAsString();CompoundTag source;
            try(var input=new DataInputStream(getClass().getResourceAsStream("/etched-batch/"+name))){source=NbtIo.read(input,NbtAccounter.unlimitedHeap());}
            var before=source.copy();var oldUrls=urls(source);var outcome=EtchedItemMigration.migrate(source,id->true,true);
            assertTrue(outcome.warnings().isEmpty(),name+": "+outcome.warnings());
            replacements+=oldUrls.stream().filter(u->!u.equals(EtchedItemMigration.replaceUrl(u))).count();
            if(EtchedItemMigration.removeCaveDisc(source,"minecraft:overworld"))removed++;
            var once=source.copy();assertEquals(0,EtchedItemMigration.migrate(source,id->true,true).changed());assertEquals(once,source);
            for(Tag raw:source.getList("block_entities",10)) {
                var e=(CompoundTag)raw;
                if(e.getInt("x")==-619&&e.getInt("y")==103&&e.getInt("z")==-614) {
                    for(Tag item:e.getList("Items",10)) {
                        var album=(CompoundTag)item;if(!album.getString("id").equals("etched:album_cover"))continue;
                        safeAlbums++;var nativeAlbum=album.getCompound("components").getCompound("etched:album_cover");assertEquals(1,nativeAlbum.getList("items",10).size());
                        assertEquals(2,urls(nativeAlbum).size());assertTrue(urls(nativeAlbum).stream().allMatch(u->u.equals("https://audio.ckorganizedcrime.com/audio/wildwildwest.ogg")));
                    }
                }
            }
            assertEquals(before.get("sections"),source.get("sections"),"World blocks must not change");
        }
        assertEquals(76,replacements);assertEquals(1,removed);assertEquals(9,safeAlbums);
    }
}
