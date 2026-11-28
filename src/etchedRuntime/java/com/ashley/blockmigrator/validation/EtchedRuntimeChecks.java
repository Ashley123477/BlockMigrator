package com.ashley.blockmigrator.validation;

import com.ashley.blockmigrator.migration.compat.EtchedItemMigration;
import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("blockmigrator")
@PrefixGameTestTemplate(false)
public final class EtchedRuntimeChecks {
    @GameTest(template="test_empty",timeoutTicks=400)
    public static void actualEtchedItemAndAlbumCodecsRetainAllTracksAfterReload(GameTestHelper helper)throws Exception {
        Path fixtures=Path.of(System.getProperty("etched.checkFixtures"));
        var manifest=JsonParser.parseString(Files.readString(fixtures.resolve("manifest.json"))).getAsJsonArray();
        int[] counts={0,0,0,0};List<String> failures=new ArrayList<>();
        for(var entry:manifest) {
            CompoundTag chunk;
            try(var in=new java.io.DataInputStream(Files.newInputStream(fixtures.resolve(entry.getAsJsonObject().get("fixture").getAsString())))) {
                chunk=NbtIo.read(in,NbtAccounter.unlimitedHeap());
            }
            var outcome=EtchedItemMigration.migrate(chunk);failures.addAll(outcome.warnings());
            EtchedItemMigration.removeCaveDisc(chunk,"minecraft:overworld");
            inspect(chunk,helper,counts,failures,0);
            for(Tag raw:chunk.getList("block_entities",10)) {
                CompoundTag saved=(CompoundTag)raw;
                if(!saved.getString("id").equals("etched:album_jukebox"))continue;
                var state=BuiltInRegistries.BLOCK.get(ResourceLocation.parse("etched:album_jukebox")).defaultBlockState();
                var entity=net.minecraft.world.level.block.entity.BlockEntity.loadStatic(net.minecraft.core.BlockPos.ZERO,state,saved,helper.getLevel().registryAccess());
                if(!(entity instanceof net.minecraft.world.Container container)){failures.add("Album jukebox failed native load");continue;}
                for(Tag rawItem:saved.getList("Items",10)) {
                    CompoundTag item=(CompoundTag)rawItem;
                    var expected=ItemStack.parse(helper.getLevel().registryAccess(),item).orElse(ItemStack.EMPTY);
                    var actual=container.getItem(item.getByte("Slot")&255);
                    if(!ItemStack.matches(expected,actual))failures.add("Jukebox inventory changed during native load");
                }
                var reload=net.minecraft.world.level.block.entity.BlockEntity.loadStatic(net.minecraft.core.BlockPos.ZERO,state,entity.saveWithFullMetadata(helper.getLevel().registryAccess()),helper.getLevel().registryAccess());
                if(!(reload instanceof net.minecraft.world.Container restored)){failures.add("Jukebox failed native reload");continue;}
                for(int slot=0;slot<container.getContainerSize();slot++)if(!ItemStack.matches(container.getItem(slot),restored.getItem(slot)))failures.add("Jukebox inventory changed after native save/reload");
                counts[3]++;
            }
        }
        var result=new LinkedHashMap<String,Object>();result.put("etchedVersion","5.1.0");result.put("nativeItemLoadSaveChecks",counts[0]);
        result.put("nativeAlbumChecks",counts[1]);result.put("safeAlbumsWithWildWildWest",counts[2]);result.put("failures",failures);
        result.put("nativeJukeboxLoadSaveChecks",counts[3]);
        Path evidence=Path.of(System.getProperty("etched.checkEvidence"));Files.createDirectories(evidence.getParent());Files.writeString(evidence,new GsonBuilder().setPrettyPrinting().create().toJson(result));
        helper.assertTrue(failures.isEmpty(),"Etched native failures: "+failures);
        helper.assertTrue(counts[0]>100,"Expected complete fixture item coverage");
        helper.assertTrue(counts[2]==9,"Expected nine preserved Wild Wild West albums");helper.succeed();
    }
    private static void inspect(Tag raw,GameTestHelper helper,int[] counts,List<String> failures,int depth)throws Exception {
        if(depth>128)throw new IllegalArgumentException("Fixture nesting exceeds 128");
        if(raw instanceof CompoundTag c) {
            if(c.getString("id").startsWith("etched:")&&c.contains("count")) {
                ItemStack stack=ItemStack.parse(helper.getLevel().registryAccess(),c).orElse(ItemStack.EMPTY);
                String id=c.getString("id");
                if(stack.isEmpty()||!BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(id)){failures.add("Item failed native decode: "+id);return;}
                var encoded=(CompoundTag)stack.save(helper.getLevel().registryAccess());
                ItemStack restored=ItemStack.parse(helper.getLevel().registryAccess(),encoded).orElse(ItemStack.EMPTY);
                if(!ItemStack.isSameItemSameComponents(stack,restored)||stack.getCount()!=restored.getCount())failures.add("Native roundtrip changed "+id);
                // Native codecs omit defaults and pad albums to nine slots. Track payloads must survive exactly.
                if(!tracks(c).equals(tracks(encoded)))failures.add("Native serializer changed track payloads: "+id);
                counts[0]++;
                if(id.equals("etched:album_cover")) {
                    counts[1]++;
                    var album=encoded.getCompound("components").getCompound("etched:album_cover");
                    long occupied=album.getList("items",10).stream().filter(t->t instanceof CompoundTag item&&!item.getString("id").isEmpty()).count();
                    if(occupied==1&&album.toString().contains("/wildwildwest.ogg"))counts[2]++;
                    // The installed playback API must actually expose the preserved album tracks.
                    var record=Class.forName("gg.moonflower.etched.api.record.PlayableRecord");
                    var tracks=(List<?>)record.getMethod("getTracks",net.minecraft.core.HolderLookup.Provider.class,ItemStack.class)
                        .invoke(null,helper.getLevel().registryAccess(),stack);
                    if(!album.getList("items",10).isEmpty()&&tracks.isEmpty())failures.add("Album has no playable tracks after load");
                }
            }
            for(String key:c.getAllKeys())if(!key.equals("sections")&&!key.startsWith("blockmigrator:legacy"))inspect(c.get(key),helper,counts,failures,depth+1);
        }else if(raw instanceof ListTag l)for(Tag child:l)inspect(child,helper,counts,failures,depth+1);
    }
    private static List<CompoundTag> tracks(Tag tag) {
        List<CompoundTag> result=new ArrayList<>();
        if(tag instanceof CompoundTag c) {
            if(c.contains("Url",Tag.TAG_STRING)) {
                CompoundTag track=c.copy();
                // MusicTrack's default literal title is omitted by its codec.
                if(track.get("Title") instanceof StringTag title&&title.getAsString().equals("Custom Music"))track.remove("Title");
                result.add(track);
            }
            for(String k:new TreeSet<>(c.getAllKeys()))if(!k.startsWith("blockmigrator:legacy"))result.addAll(tracks(c.get(k)));
        }else if(tag instanceof ListTag list)for(Tag child:list)result.addAll(tracks(child));
        return result;
    }
}
