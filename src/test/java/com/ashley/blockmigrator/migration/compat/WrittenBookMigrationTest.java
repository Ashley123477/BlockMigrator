package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.TestSupport;
import net.minecraft.nbt.*;
import net.minecraft.world.item.component.WrittenBookContent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WrittenBookMigrationTest {
    @BeforeAll static void bootstrap() { TestSupport.ensureBootstrapped(); }

    private CompoundTag chunk(String page) {
        CompoundTag old = new CompoundTag();
        old.putString("title", "Cocaine Laws"); old.putString("author", "Ashley1");
        old.putBoolean("resolved", true);
        ListTag pages = new ListTag();
        if (page != null) pages.add(StringTag.valueOf(page));
        old.put("pages", pages);
        CompoundTag item = new CompoundTag();
        item.putString("id", "minecraft:written_book"); item.putByte("Count", (byte) 1);
        item.putByte("Slot", (byte) 3); item.put("tag", old);
        ListTag items = new ListTag(); items.add(item);
        CompoundTag cabinet = new CompoundTag(); cabinet.putString("id", "cfm:desk_cabinet"); cabinet.put("Items", items);
        ListTag entities = new ListTag(); entities.add(cabinet);
        CompoundTag chunk = new CompoundTag(); chunk.put("block_entities", entities);
        return chunk;
    }

    private CompoundTag item(CompoundTag chunk) {
        return chunk.getList("block_entities", 10).getCompound(0).getList("Items", 10).getCompound(0);
    }

    @Test void cabinetBookConvertsWithStyledPagesAndIsIdempotent() {
        var chunk = chunk("{\"text\":\"Keep this text\",\"bold\":true}");
        assertEquals(1, WrittenBookMigration.migrate(chunk).books());
        var stack = item(chunk);
        var content = WrittenBookContent.CODEC.parse(NbtOps.INSTANCE,
                stack.getCompound("components").getCompound("minecraft:written_book_content")).getOrThrow();
        assertEquals("Cocaine Laws", content.title().raw()); assertEquals("Ashley1", content.author());
        assertEquals("Keep this text", content.pages().getFirst().raw().getString());
        assertTrue(content.pages().getFirst().raw().getStyle().isBold());
        assertEquals(1, stack.getInt("count")); assertEquals(3, stack.getByte("Slot"));
        assertEquals(0, WrittenBookMigration.migrate(chunk).books());
    }

    @Test void emptyOriginalPagesStayEmptyAndModernContentsWin() {
        var chunk = chunk(null);
        assertEquals(1, WrittenBookMigration.migrate(chunk).books());
        assertTrue(item(chunk).getCompound("components").getCompound("minecraft:written_book_content").getList("pages", 10).isEmpty());
        item(chunk).getCompound("tag").putString("title", "Old title changed");
        var before = chunk.copy();
        assertEquals(0, WrittenBookMigration.migrate(chunk).books()); assertEquals(before, chunk);
    }

    @Test void invalidBookLeavesEntireOriginalStackUntouched() {
        var chunk = chunk("{broken");
        var before = chunk.copy();
        var outcome = WrittenBookMigration.migrate(chunk);
        assertEquals(0, outcome.books()); assertFalse(outcome.warnings().isEmpty());
        assertEquals(before, chunk);
    }
}
