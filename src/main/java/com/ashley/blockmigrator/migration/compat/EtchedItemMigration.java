package com.ashley.blockmigrator.migration.compat;

import com.google.gson.JsonParser;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.JsonOps;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Predicate;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.datafix.fixes.References;

/** Native Etched component conversion and user-approved, exact-source URL replacements. */
public final class EtchedItemMigration {
    private EtchedItemMigration() {}
    private static final List<String> PATTERNS=List.of("flat","cross","eye","parallel","star","gold");
    private static final Map<String,String> URLS=loadUrls();
    private static final String CAVE="https://soundcloud.com/user-415241732/cave-sounds";
    public record Outcome(int changed, List<String> warnings) {}

    private static Map<String,String> loadUrls() {
        try(var in=EtchedItemMigration.class.getResourceAsStream("/etched_url_replacements.json")) {
            if(in==null)throw new IllegalStateException("Missing approved Etched URL resource");
            var json=JsonParser.parseReader(new java.io.InputStreamReader(in,StandardCharsets.UTF_8)).getAsJsonObject();
            Map<String,String> result=new HashMap<>();
            json.getAsJsonObject("url_replacements").entrySet().forEach(e->result.put(e.getKey(),e.getValue().getAsString()));
            return Map.copyOf(result);
        }catch(java.io.IOException e){throw new IllegalStateException("Cannot load approved Etched URLs",e);}
    }
    static String canonical(String url) {return url.split("[?#]",2)[0];}
    static String replaceUrl(String url) {return URLS.getOrDefault(canonical(url),url);}
    private static boolean componentsPresent() {
        return List.of("etched:music","etched:disc_appearance","etched:album_cover").stream()
            .allMatch(id->BuiltInRegistries.DATA_COMPONENT_TYPE.containsKey(ResourceLocation.parse(id)));
    }
    public static Outcome migrate(CompoundTag root) {
        return migrate(root,id->BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(id)),componentsPresent());
    }
    static Outcome migrate(CompoundTag root,Predicate<String> registered,boolean componentsAvailable) {
        if(!componentsAvailable || !contains(root,0))return new Outcome(0,List.of());
        List<String> warnings=new ArrayList<>();int changed=visit(root,0,registered,warnings);
        return new Outcome(changed,List.copyOf(warnings));
    }
    private static boolean etched(CompoundTag t) {
        return t.getString("id").startsWith("etched:") && SavedPayloadClassification.isItem(t,"");
    }
    private static boolean contains(Tag tag,int depth) {
        if(depth>128)return false;
        if(tag instanceof CompoundTag c) {
            if(etched(c))return true;
            for(String k:c.getAllKeys())if(!SavedPayloadClassification.archived(k)&&contains(c.get(k),depth+1))return true;
        }else if(tag instanceof ListTag l)for(Tag child:l)if(contains(child,depth+1))return true;
        return false;
    }
    private static int visit(Tag raw,int depth,Predicate<String> registered,List<String> warnings) {
        if(depth>128)throw new IllegalArgumentException("Etched nesting exceeds 128");
        int changed=0;
        if(raw instanceof CompoundTag c) {
            if(etched(c)) {
                if(!registered.test(c.getString("id")))return 0;
                try {
                    CompoundTag converted=convert(c,registered,depth);
                    if(!converted.equals(c)){replace(c,converted);return 1;}
                }catch(RuntimeException error){warnings.add("Etched stack retained unchanged: "+error.getMessage());}
                return 0;
            }
            for(String key:List.copyOf(c.getAllKeys()))if(!SavedPayloadClassification.archived(key))changed+=visit(c.get(key),depth+1,registered,warnings);
        }else if(raw instanceof ListTag l)for(Tag child:l)changed+=visit(child,depth+1,registered,warnings);
        return changed;
    }
    static CompoundTag item(CompoundTag source) {
        if(!etched(source)||!componentsPresent())return source;
        return convert(source,id->BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(id)),0);
    }
    static CompoundTag convert(CompoundTag source,Predicate<String> registered,int depth) {
        if(depth>128)throw new IllegalArgumentException("Etched nesting exceeds 128");
        if(EmptyItemStackMigration.empty(source))return new CompoundTag();
        if(!registered.test(source.getString("id")))throw new IllegalArgumentException("Unregistered Etched album item: "+source.getString("id"));
        CompoundTag result=source.copy();
        if(result.contains("Count")&&!result.contains("count")) {
            result=(CompoundTag)DataFixers.getDataFixer().update(References.ITEM_STACK,
                new Dynamic<>(NbtOps.INSTANCE,result),2975,SharedConstants.getCurrentVersion().getDataVersion().getVersion()).getValue();
        }
        // Inventory metadata is outside ItemStack's codec and must stay outside album members.
        if(source.contains("Slot"))result.put("Slot",source.get("Slot").copy());
        if(source.contains("realCount"))result.put("realCount",source.get("realCount").copy());
        CompoundTag components=result.getCompound("components").copy();
        CompoundTag legacy=components.getCompound("minecraft:custom_data").copy();
        if(source.contains("tag",Tag.TAG_COMPOUND)) {
            // DFU relocates this data; it also migrates display/enchantment metadata.
            for(String key:List.of("Music","DiscColor","LabelColor","Pattern","Records","CoverRecord"))
                if(source.getCompound("tag").contains(key)&&!legacy.contains(key))legacy.put(key,source.getCompound("tag").get(key).copy());
        }
        if(legacy.contains("Music")&&!components.contains("etched:music")) {
            ListTag music=new ListTag();Tag old=legacy.get("Music");
            if(old instanceof CompoundTag t)music.add(track(t,true));
            else if(old instanceof ListTag list) {
                for(Tag raw:list){if(!(raw instanceof CompoundTag t))throw new IllegalArgumentException("Music track is not a compound");music.add(track(t,true));}
            }else throw new IllegalArgumentException("Unsupported Music payload");
            if(music.isEmpty())throw new IllegalArgumentException("Empty Music payload");
            components.put("etched:music",music);legacy.remove("Music");
        }
        if(components.contains("etched:music")) {
            Tag raw=components.get("etched:music");
            if(!(raw instanceof ListTag list))throw new IllegalArgumentException("Native music must be a list");
            ListTag updated=new ListTag();
            for(Tag t:list){if(!(t instanceof CompoundTag c))throw new IllegalArgumentException("Native track is not a compound");updated.add(track(c,false));}
            components.put("etched:music",updated);
        }
        if((legacy.contains("DiscColor")||legacy.contains("LabelColor")||legacy.contains("Pattern"))&&!components.contains("etched:disc_appearance")) {
            int pattern=legacy.getInt("Pattern");
            if(pattern<0||pattern>=PATTERNS.size())throw new IllegalArgumentException("Invalid Etched pattern: "+pattern);
            CompoundTag appearance=new CompoundTag();appearance.putString("pattern",PATTERNS.get(pattern));
            appearance.putInt("discColor",color(legacy,"DiscColor",5329233));
            if(legacy.contains("LabelColor")&&!legacy.contains("LabelColor",Tag.TAG_COMPOUND))throw new IllegalArgumentException("Unsupported LabelColor");
            CompoundTag label=legacy.getCompound("LabelColor");
            appearance.putInt("labelPrimaryColor",color(label,"Primary",16777215));
            appearance.putInt("labelSecondaryColor",color(label,"Secondary",16777215));
            components.put("etched:disc_appearance",appearance);
            legacy.remove("DiscColor");legacy.remove("LabelColor");legacy.remove("Pattern");
        }
        if((legacy.contains("Records")||legacy.contains("CoverRecord"))&&!components.contains("etched:album_cover")) {
            ListTag items=new ListTag();
            if(legacy.contains("Records")&&!(legacy.get("Records") instanceof ListTag))throw new IllegalArgumentException("Records must be a list");
            ListTag records=legacy.contains("Records")?(ListTag)legacy.get("Records"):new ListTag();
            if(records.size()>9)throw new IllegalArgumentException("Album exceeds nine slots");
            for(Tag raw:records){if(!(raw instanceof CompoundTag c))throw new IllegalArgumentException("Album member is not a compound");items.add(member(c,registered,depth+1));}
            CompoundTag album=new CompoundTag();album.put("items",items);
            if(legacy.contains("CoverRecord")&&!legacy.contains("CoverRecord",Tag.TAG_COMPOUND))throw new IllegalArgumentException("Invalid CoverRecord");
            album.put("coverStack",member(legacy.getCompound("CoverRecord"),registered,depth+1));
            components.put("etched:album_cover",album);legacy.remove("Records");legacy.remove("CoverRecord");
        }
        if(components.contains("etched:album_cover")) {
            if(!components.contains("etched:album_cover",Tag.TAG_COMPOUND))throw new IllegalArgumentException("Native album is not a compound");
            CompoundTag album=components.getCompound("etched:album_cover").copy();ListTag items=new ListTag();
            if(album.contains("items")&&!(album.get("items") instanceof ListTag))throw new IllegalArgumentException("Native album items must be a list");
            ListTag members=album.contains("items")?(ListTag)album.get("items"):new ListTag();
            if(members.size()>9)throw new IllegalArgumentException("Native album exceeds nine slots");
            for(Tag raw:members){if(!(raw instanceof CompoundTag c))throw new IllegalArgumentException("Native album member is not a compound");items.add(member(c,registered,depth+1));}
            if(album.contains("coverStack")&&!album.contains("coverStack",Tag.TAG_COMPOUND))throw new IllegalArgumentException("Invalid native coverStack");
            album.put("items",items);album.put("coverStack",member(album.getCompound("coverStack"),registered,depth+1));components.put("etched:album_cover",album);
        }
        // Boomboxes and other Etched items can hold another stack in custom data.
        visit(legacy,depth+1,registered,new ArrayList<>());
        if(legacy.isEmpty())components.remove("minecraft:custom_data");else components.put("minecraft:custom_data",legacy);
        if(!components.isEmpty())result.put("components",components);
        return result;
    }
    private static CompoundTag member(CompoundTag old,Predicate<String> registered,int depth) {
        if(old.isEmpty()||EmptyItemStackMigration.empty(old))return new CompoundTag();
        if(etched(old)) {
            var converted=convert(old,registered,depth);converted.remove("Slot");converted.remove("realCount");return converted;
        }
        return TradingPostMigration.item(old);
    }
    private static CompoundTag track(CompoundTag old,boolean legacy) {
        if(!old.contains("Url",Tag.TAG_STRING))throw new IllegalArgumentException("Track has no Url");
        CompoundTag result=old.copy();result.putString("Url",replaceUrl(old.getString("Url")));
        if(legacy&&old.contains("Title")) {
            if(!old.contains("Title",Tag.TAG_STRING))throw new IllegalArgumentException("Legacy title must be JSON text");
            Tag title=JsonOps.INSTANCE.convertTo(NbtOps.INSTANCE,JsonParser.parseString(old.getString("Title")));
            var component=ComponentSerialization.CODEC.parse(NbtOps.INSTANCE,title).getOrThrow();
            result.put("Title",ComponentSerialization.CODEC.encodeStart(NbtOps.INSTANCE,component).getOrThrow());
        }
        return result;
    }
    private static int color(CompoundTag tag,String key,int fallback) {
        if(!tag.contains(key))return fallback;
        if(!tag.contains(key,Tag.TAG_ANY_NUMERIC))throw new IllegalArgumentException("Color is not numeric: "+key);
        int color=tag.getInt(key);if(color<0||color>0xffffff)throw new IllegalArgumentException("Color out of range: "+key);return color;
    }
    private static void replace(CompoundTag target,CompoundTag value) {
        for(String key:List.copyOf(target.getAllKeys()))target.remove(key);
        for(String key:value.getAllKeys())target.put(key,value.get(key));
    }
    /** Explicit disc-only removal; dimension, holder, coordinates and source track must all match. */
    public static boolean removeCaveDisc(CompoundTag chunk,String dimension) {
        if(!dimension.equals("minecraft:overworld"))return false;
        boolean changed=false;
        for(Tag raw:chunk.getList("block_entities",Tag.TAG_COMPOUND)) {
            CompoundTag e=(CompoundTag)raw;
            if(!e.getString("id").equals("etched:album_jukebox")||e.getInt("x")!=-523||e.getInt("y")!=104||e.getInt("z")!=-614)continue;
            ListTag kept=new ListTag();
            for(Tag item:e.getList("Items",Tag.TAG_COMPOUND)) {
                CompoundTag stack=(CompoundTag)item;
                if(stack.getString("id").equals("etched:etched_music_disc")&&hasCave(stack))changed=true;
                else kept.add(stack.copy());
            }
            e.put("Items",kept);
        }
        return changed;
    }
    private static boolean hasCave(CompoundTag t) {
        if(t.contains("Url",Tag.TAG_STRING)&&canonical(t.getString("Url")).equals(CAVE))return true;
        for(String key:t.getAllKeys())if(!SavedPayloadClassification.archived(key)) {
            Tag raw=t.get(key);
            if(raw instanceof CompoundTag c&&hasCave(c))return true;
            if(raw instanceof ListTag l)for(Tag child:l)if(child instanceof CompoundTag c&&hasCave(c))return true;
        }
        return false;
    }
}
