package com.ashley.blockmigrator.migration.compat;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.item.component.WritableBookContent;

/** Recovers legacy book stacks inside serialized block-entity inventories. */
public final class WrittenBookMigration {
    private WrittenBookMigration() {}
    public record Outcome(int books, List<String> warnings) {}

    public static Outcome migrate(CompoundTag chunk) {
        ListTag originals = chunk.getList("block_entities", Tag.TAG_COMPOUND);
        ListTag updated = null;
        List<String> warnings = new ArrayList<>();
        int count = 0;
        for (int i = 0; i < originals.size(); i++) {
            CompoundTag original = originals.getCompound(i);
            if (!containsLegacyBook(original, 0)) continue;
            CompoundTag copy = original.copy();
            int converted = visit(copy, 0, warnings);
            if (converted > 0) {
                if (updated == null) updated = originals.copy();
                updated.set(i, copy);
                count += converted;
            }
        }
        if (updated != null) chunk.put("block_entities", updated);
        return new Outcome(count, List.copyOf(warnings));
    }

    private static boolean legacy(CompoundTag item) {
        boolean writable = item.getString("id").equals("minecraft:writable_book");
        return (writable || item.getString("id").equals("minecraft:written_book"))
                && item.contains("tag", Tag.TAG_COMPOUND)
                && (writable ? item.getCompound("tag").contains("pages", Tag.TAG_LIST)
                    : item.getCompound("tag").contains("title", Tag.TAG_STRING) && item.getCompound("tag").contains("author", Tag.TAG_STRING))
                && !item.getCompound("components").contains(writable ? "minecraft:writable_book_content" : "minecraft:written_book_content");
    }

    private static boolean containsLegacyBook(Tag tag, int depth) {
        if (depth > 64) return false;
        if (tag instanceof CompoundTag compound) {
            if (legacy(compound)) return true;
            for (String key : compound.getAllKeys()) {
                if (containsLegacyBook(compound.get(key), depth + 1)) return true;
            }
        } else if (tag instanceof ListTag list) {
            for (Tag child : list) if (containsLegacyBook(child, depth + 1)) return true;
        }
        return false;
    }

    private static int visit(Tag tag, int depth, List<String> warnings) {
        if (depth > 64) return 0;
        int count = 0;
        if (tag instanceof CompoundTag item) {
            if (legacy(item)) {
                boolean writable = item.getString("id").equals("minecraft:writable_book");
                CompoundTag old = item.getCompound("tag");
                CompoundTag content = new CompoundTag();
                CompoundTag title = new CompoundTag();
                title.putString("raw", old.getString("title"));
                if (old.contains("filtered_title", Tag.TAG_STRING)) title.putString("filtered", old.getString("filtered_title"));
                if (!writable) {
                    content.put("title", title);
                    content.putString("author", old.getString("author"));
                    content.putInt("generation", old.getInt("generation"));
                    content.putBoolean("resolved", old.getBoolean("resolved"));
                }
                ListTag pages = new ListTag();
                ListTag oldPages = old.getList("pages", Tag.TAG_STRING);
                CompoundTag filtered = old.getCompound("filtered_pages");
                for (int i = 0; i < oldPages.size(); i++) {
                    CompoundTag page = new CompoundTag();
                    page.putString("raw", oldPages.getString(i));
                    if (filtered.contains(Integer.toString(i), Tag.TAG_STRING)) {
                        page.putString("filtered", filtered.getString(Integer.toString(i)));
                    }
                    pages.add(page);
                }
                content.put("pages", pages);
                var validation = writable ? WritableBookContent.CODEC.parse(NbtOps.INSTANCE, content)
                        : WrittenBookContent.CODEC.parse(NbtOps.INSTANCE, content);
                if (validation.error().isPresent()) {
                    warnings.add("Legacy written book left unchanged: " + validation.error().get().message());
                    return 0;
                }
                CompoundTag components = item.getCompound("components").copy();
                components.put(writable ? "minecraft:writable_book_content" : "minecraft:written_book_content", content);
                item.put("components", components);
                if (!item.contains("count", Tag.TAG_ANY_NUMERIC)) {
                    item.putInt("count", item.contains("Count", Tag.TAG_ANY_NUMERIC) ? item.getInt("Count") : 1);
                }
                return 1;
            }
            for (String key : List.copyOf(item.getAllKeys())) count += visit(item.get(key), depth + 1, warnings);
        } else if (tag instanceof ListTag list) {
            for (Tag child : list) count += visit(child, depth + 1, warnings);
        }
        return count;
    }
}
