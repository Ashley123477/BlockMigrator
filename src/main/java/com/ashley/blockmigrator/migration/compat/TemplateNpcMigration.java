package com.ashley.blockmigrator.migration.compat;

import java.io.IOException;
import java.util.*;
import java.util.function.Function;
import net.minecraft.nbt.*;

/** Reuses verified native NPC serialization; never guesses an unknown template NPC. */
final class TemplateNpcMigration {
    private TemplateNpcMigration() {}

    static CompoundTag prepare(CompoundTag original, CompoundTag upgraded) throws IOException {
        FlashNpcBundle[] cached = {null};
        return prepare(original, upgraded, id -> {
            if (cached[0] == null) {
                try { cached[0] = FlashNpcBundle.bundled(); }
                catch (IOException failure) { throw new IllegalArgumentException("Cannot read verified NPC conversion data", failure); }
            }
            return cached[0].npcs.get(id);
        });
    }

    static CompoundTag prepare(CompoundTag original, CompoundTag upgraded, Function<UUID, CompoundTag> known) {
        ListTag originals = original.getList("entities", Tag.TAG_COMPOUND);
        boolean needed = false;
        for (Tag raw : originals) if (contains(((CompoundTag) raw).getCompound("nbt"), 0)) needed = true;
        if (!needed) return upgraded;
        var output = upgraded.copy();
        var records = output.getList("entities", Tag.TAG_COMPOUND);
        if (records.size() != originals.size()) throw new IllegalArgumentException("Template entity count changed during vanilla upgrade");
        for (int i = 0; i < records.size(); i++) {
            var old = originals.getCompound(i); var next = records.getCompound(i);
            if (!contains(old.getCompound("nbt"), 0)) continue;
            for (String position : List.of("pos", "blockPos"))
                if (!Objects.equals(old.get(position), next.get(position)))
                    throw new IllegalArgumentException("Template NPC position changed during vanilla upgrade");
            next.put("nbt", entity(old.getCompound("nbt"), next.getCompound("nbt"), known, 0));
        }
        return output;
    }

    private static boolean contains(CompoundTag entity, int depth) {
        if (depth > 64) throw new IllegalArgumentException("Template NPC nesting exceeds 64");
        if (entity.getString("id").equals("flashnpcs:npc")) return true;
        for (Tag raw : entity.getList("Passengers", Tag.TAG_COMPOUND))
            if (contains((CompoundTag) raw, depth + 1)) return true;
        return false;
    }

    private static CompoundTag entity(CompoundTag old, CompoundTag upgraded, Function<UUID, CompoundTag> known, int depth) {
        if (depth > 64) throw new IllegalArgumentException("Template NPC nesting exceeds 64");
        if (old.getString("id").equals("flashnpcs:npc")) {
            if (!old.hasUUID("UUID") || !upgraded.hasUUID("UUID")
                    || !old.getUUID("UUID").equals(upgraded.getUUID("UUID"))
                    || !upgraded.getString("id").equals("flashnpcs:npc"))
                throw new IllegalArgumentException("Template NPC identity changed during vanilla upgrade");
            UUID uuid = old.getUUID("UUID"); var nativeNpc = known.apply(uuid);
            if (nativeNpc == null || !nativeNpc.hasUUID("UUID") || !uuid.equals(nativeNpc.getUUID("UUID"))
                    || !Set.of("customnpcs:customnpc", "customnpcs:customnpcalex").contains(nativeNpc.getString("id")))
                throw new IllegalArgumentException("No verified template NPC successor for " + uuid);
            if (!profile(old).equals(profile(FlashNpcBundle.source(nativeNpc))))
                throw new IllegalArgumentException("Template NPC differs from its verified profile: " + uuid);
            var result = nativeNpc.copy();
            // Preserve the exact template source, including runtime counters and caps
            // that differ from the world's NPC snapshot. Active native behavior comes
            // from the verified equivalent profile, not from arbitrary legacy fields.
            result.getCompound("NeoForgeData").getCompound(FlashNpcMigration.MARKER).put("source", old.copy());
            return result;
        }
        var result = upgraded.copy();
        var before = old.getList("Passengers", Tag.TAG_COMPOUND);
        var after = result.getList("Passengers", Tag.TAG_COMPOUND);
        if (before.size() != after.size()) throw new IllegalArgumentException("Template NPC passenger count changed during vanilla upgrade");
        for (int i = 0; i < before.size(); i++)
            if (contains(before.getCompound(i), depth + 1))
                after.set(i, entity(before.getCompound(i), after.getCompound(i), known, depth + 1));
        return result;
    }

    private static CompoundTag profile(CompoundTag source) {
        var result = source.copy();
        if (result.contains("Spigot.ticksLived") && !(result.get("Spigot.ticksLived") instanceof NumericTag))
            throw new IllegalArgumentException("Invalid legacy NPC lifetime counter");
        result.remove("Spigot.ticksLived");
        if (result.contains("Attributes")) {
            if (!(result.get("Attributes") instanceof ListTag list) || !list.isEmpty() && list.getElementType() != Tag.TAG_COMPOUND)
                throw new IllegalArgumentException("Invalid legacy NPC attribute list");
            var sorted = new TreeMap<String, CompoundTag>();
            for (Tag raw : result.getList("Attributes", Tag.TAG_COMPOUND)) {
                var attribute = (CompoundTag) raw; String name = attribute.getString("Name");
                if (name.isEmpty() || sorted.putIfAbsent(name, attribute.copy()) != null)
                    throw new IllegalArgumentException("Ambiguous legacy NPC attribute");
            }
            var canonical = new ListTag(); sorted.values().forEach(canonical::add); result.put("Attributes", canonical);
        }
        var caps = result.getCompound("ForgeCaps");
        var radiation = caps.getCompound("mekanism:radiation");
        if (radiation.size() == 1 && radiation.get("radiation") instanceof NumericTag value
                && (value.getAsDouble() == 0 || value.getAsDouble() == 1e-7)) {
            caps.remove("mekanism:radiation");
            if (caps.isEmpty()) result.remove("ForgeCaps");
        }
        return result;
    }
}
