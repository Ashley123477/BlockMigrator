package com.ashley.blockmigrator.migration.compat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import net.minecraft.nbt.*;
import dev.ftb.mods.ftblibrary.snbt.SNBT;

/** Three-way migration: update approved source fields while preserving unrelated quests/edits. */
final class FlashNpcQuestMerge {
    static CompoundTag parse(byte[] bytes) throws IOException {
        CompoundTag tag = SNBT.readLines(Arrays.asList(new String(bytes, StandardCharsets.UTF_8).split("\\R", -1)));
        if (tag == null) throw new IOException("Invalid FTB quest SNBT"); return tag;
    }
    static byte[] encode(CompoundTag tag) { return (String.join("\n", SNBT.writeLines(tag)) + "\n").getBytes(StandardCharsets.UTF_8); }

    static void plan(FlashNpcBundle bundle, Path game, Map<Path,byte[]> replacements, Map<Path,byte[]> observed) throws IOException {
        Path root = FlashNpcTransaction.safe(game, "config/ftbquests/quests");
        Map<String,CompoundTag> existing = new TreeMap<>(); Map<String,String> owners = new HashMap<>();
        if (Files.exists(root)) try (var paths = Files.walk(root)) {
            for (Path path : paths.sorted().toList()) {
                if (Files.isSymbolicLink(path)) throw new IOException("Redirected quest path: " + path);
                if (!path.toString().endsWith(".snbt")) continue;
                path = FlashNpcTransaction.safe(game, game.relativize(path).toString());
                byte[] raw = FlashNpcTransaction.readSafe(path); observed.put(path, raw);
                String relative = root.relativize(path).toString().replace('\\','/');
                CompoundTag tag = parse(raw); existing.put(relative, tag); index(tag, relative, owners);
            }
        }
        for (var entry : bundle.files.entrySet()) {
            if (!entry.getKey().startsWith("quests/")) continue;
            String relative = entry.getKey().substring(7);
            Path destination = FlashNpcTransaction.safe(game, "config/ftbquests/quests/" + relative);
            CompoundTag nativeTag = parse(entry.getValue()); Map<String,String> claimed = new HashMap<>(); index(nativeTag, relative, claimed);
            for (String id : claimed.keySet())
                if (owners.containsKey(id) && !owners.get(id).equals(relative)) throw new IOException("FTB quest ID collision: " + id + " in " + owners.get(id));
            CompoundTag current = existing.get(relative);
            if (current == null) { observed.put(destination, null); replacements.put(destination, entry.getValue()); existing.put(relative, nativeTag); continue; }
            CompoundTag original = parse(bundle.files.get("quest-originals/" + relative));
            CompoundTag result = current.copy();
            // Export contains only the linked closure; never remove other quests from a chapter.
            if (nativeTag.contains("quests", 9)) {
                ListTag quests = current.getList("quests", 10).copy(); Map<String,CompoundTag> originals = keyed(original.getList("quests",10));
                Set<String> selected = new HashSet<>();
                for (Tag entryTag : nativeTag.getList("quests", 10)) {
                    CompoundTag wanted = (CompoundTag) entryTag; String id = wanted.getString("id"); selected.add(id);
                    int found = -1;
                    for (int i=0; i<quests.size(); i++) if (quests.getCompound(i).getString("id").equals(id)) { if (found >= 0) throw new IOException("Duplicate quest " + id); found = i; }
                    if (found < 0) quests.add(wanted.copy());
                    else quests.set(found, merge(originals.get(id), wanted, quests.getCompound(found), relative + "/quests/" + id));
                }
                CompoundTag oldHeader = original.copy(), newHeader = nativeTag.copy(), curHeader = current.copy();
                oldHeader.remove("quests"); newHeader.remove("quests"); curHeader.remove("quests");
                if (!curHeader.getString("id").equals(newHeader.getString("id"))) throw new IOException("Existing chapter identity differs: " + relative);
                result = (CompoundTag)merge(oldHeader, newHeader, curHeader, relative);
                result.put("quests", quests);
            } else result = (CompoundTag)merge(original, nativeTag, current, relative);
            if (!result.equals(current)) replacements.put(destination, encode(result));
            existing.put(relative, result);
        }
        // Includes unrelated existing definitions: duplicates remain a hard startup failure.
        Map<String,String> finalOwners = new HashMap<>();
        for (var entry : existing.entrySet()) index(entry.getValue(), entry.getKey(), finalOwners);
    }

    static Tag merge(Tag before, Tag after, Tag current, String path) throws IOException {
        if (Objects.equals(before, after) || Objects.equals(current, after)) return current == null ? null : current.copy();
        if (Objects.equals(current, before)) return after == null ? null : after.copy();
        if (current == null && path.endsWith("/icon")) return null; // Preserve an existing target default-icon choice.
        if (path.endsWith("/icon") && !itemId(current).equals(itemId(before)) && !itemId(current).equals(itemId(after)))
            return current.copy(); // A target-side replacement icon is already installed; retain it.
        if (before == null && after instanceof CompoundTag desired && current instanceof CompoundTag existing && path.endsWith("/components")) {
            CompoundTag result=existing.copy();
            for(String key:desired.getAllKeys())if(!result.contains(key))result.put(key,desired.get(key).copy());
            return result; // Retain already converted book formatting/component values; add only missing source-derived defaults.
        }
        // Other migration passes may already have expanded a shorthand item and changed its ID.
        // Treat the source shorthand as the equivalent count-one stack, so known component deltas
        // can merge without overwriting a target administrator's unrelated edits.
        if (before instanceof StringTag text && text.getAsString().matches("[a-z0-9_.-]+:[a-z0-9_./-]+") && after instanceof CompoundTag item && item.contains("id",8) && current instanceof CompoundTag) {
            CompoundTag expanded=new CompoundTag();expanded.putString("id",text.getAsString());expanded.putInt("count",1);
            return merge(expanded,after,current,path);
        }
        if (before instanceof CompoundTag old && after instanceof CompoundTag next && current instanceof CompoundTag now) {
            CompoundTag result = now.copy(); Set<String> keys = new TreeSet<>(old.getAllKeys()); keys.addAll(next.getAllKeys());
            for (String key : keys) {
                Tag value = merge(old.get(key), next.get(key), now.get(key), path + "/" + key);
                if (value == null) result.remove(key); else result.put(key, value);
            }
            return result;
        }
        if (before instanceof ListTag old && after instanceof ListTag next && current instanceof ListTag now && identifiable(old) && identifiable(next) && identifiable(now)) {
            Map<String,CompoundTag> originals = keyed(old), targets = keyed(next), present = keyed(now); ListTag result = new ListTag();
            for (Tag child : now) {
                String id = ((CompoundTag)child).getString("id");
                Tag value = originals.containsKey(id) ? merge(originals.get(id), targets.get(id), child, path + "/" + id) : child.copy();
                if (value != null) result.add(value);
            }
            for (var entry : targets.entrySet()) if (!present.containsKey(entry.getKey())) {
                Tag value = merge(originals.get(entry.getKey()), entry.getValue(), null, path + "/" + entry.getKey());
                if (value != null) result.add(value);
            }
            return result;
        }
        if (before instanceof ListTag old && after instanceof ListTag next && current instanceof ListTag now && old.size()==next.size() && now.size()==old.size()) {
            ListTag result=new ListTag();
            for(int i=0;i<old.size();i++)result.add(merge(old.get(i),next.get(i),now.get(i),path+"/"+i));
            return result;
        }
        throw new IOException("Linked quest field differs from both source and migrated data; preserved without overwrite: " + path);
    }
    static boolean identifiable(ListTag list) {
        Set<String> ids = new HashSet<>();
        for (Tag child : list) if (!(child instanceof CompoundTag c) || c.getString("id").isEmpty() || !ids.add(c.getString("id"))) return false;
        return true;
    }
    static String itemId(Tag tag) { return tag instanceof StringTag text ? text.getAsString() : tag instanceof CompoundTag c ? c.getString("id") : ""; }
    static Map<String,CompoundTag> keyed(ListTag list) throws IOException {
        Map<String,CompoundTag> result = new LinkedHashMap<>();
        for (Tag child : list) {
            CompoundTag compound = (CompoundTag)child; String id = compound.getString("id");
            if (id.isEmpty() || result.putIfAbsent(id,compound) != null) throw new IOException("Duplicate/invalid quest definition ID: " + id);
        }
        return result;
    }
    static void index(Tag tag, String file, Map<String,String> owners) throws IOException {
        if (tag instanceof CompoundTag c) {
            String id = c.getString("id");
            if (id.matches("[0-9A-Fa-f]{16}") && owners.putIfAbsent(id.toUpperCase(Locale.ROOT), file) != null)
                throw new IOException("Duplicate FTB quest definition ID: " + id);
            for (String key : c.getAllKeys()) index(c.get(key),file,owners);
        } else if (tag instanceof ListTag list) for (Tag child : list) index(child,file,owners);
    }
}
