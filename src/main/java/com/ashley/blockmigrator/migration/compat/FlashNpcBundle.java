package com.ashley.blockmigrator.migration.compat;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipInputStream;
import net.minecraft.nbt.*;

/** This city's verified serialized data, shipped privately without skins or third-party code. */
final class FlashNpcBundle {
    final JsonObject manifest;
    final Map<String,byte[]> files;
    final Map<UUID,CompoundTag> npcs = new LinkedHashMap<>();
    final Map<UUID,JsonObject> records = new LinkedHashMap<>();
    final String id;

    FlashNpcBundle(InputStream input) throws IOException {
        Map<String,byte[]> entries = new LinkedHashMap<>(); long total = 0;
        try (ZipInputStream zip = new ZipInputStream(input)) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                String name = entry.getName();
                if (entry.isDirectory() || name.contains("\\") || name.startsWith("/") || name.contains("..") || entries.containsKey(name))
                    throw new IOException("Invalid/duplicate NPC bundle entry: " + name);
                byte[] raw = zip.readNBytes(16 * 1024 * 1024 + 1); total += raw.length;
                if (raw.length > 16 * 1024 * 1024 || total > 64L * 1024 * 1024) throw new IOException("NPC bundle exceeds size limit");
                entries.put(name, raw);
            }
        }
        if (!entries.containsKey("manifest.json")) throw new IOException("Missing NPC bundle manifest");
        manifest = JsonParser.parseString(new String(entries.remove("manifest.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        if (manifest.get("format").getAsInt() != 1) throw new IOException("Unsupported NPC bundle format");
        id = manifest.get("bundleId").getAsString(); files = Collections.unmodifiableMap(entries);
        if (!files.keySet().equals(manifest.getAsJsonObject("files").keySet())) throw new IOException("NPC bundle file list mismatch");
        for (var entry : files.entrySet())
            if (!FlashNpcTransaction.hash(entry.getValue()).equals(manifest.getAsJsonObject("files").get(entry.getKey()).getAsString()))
                throw new IOException("Corrupt NPC migration payload: " + entry.getKey());
        for (var element : manifest.getAsJsonArray("npcs")) {
            JsonObject row = element.getAsJsonObject(); UUID uuid = UUID.fromString(row.get("uuid").getAsString());
            CompoundTag npc = nbt(files.get("npcs/" + uuid + ".nbt"));
            if (!npc.hasUUID("UUID") || !uuid.equals(npc.getUUID("UUID")) || !npc.getString("id").startsWith("customnpcs:") || npcs.containsKey(uuid))
                throw new IOException("Invalid/duplicate NPC payload: " + uuid);
            CompoundTag source = source(npc);
            if (!source.hasUUID("UUID") || !uuid.equals(source.getUUID("UUID")) || !source.getString("id").equals("flashnpcs:npc"))
                throw new IOException("NPC source recovery payload mismatch: " + uuid);
            String sourceFile = row.get("sourceFile").getAsString();
            if (!sourceFile.startsWith("world/") || !sourceFile.endsWith(".mca") || !Path.of(sourceFile).getParent().getFileName().toString().equals("entities"))
                throw new IOException("Invalid archived NPC location: " + sourceFile);
            if (row.get("slot").getAsInt() < 0 || row.get("slot").getAsInt() > 1023) throw new IOException("Invalid NPC region slot");
            npcs.put(uuid, npc); records.put(uuid, row);
        }
        if (npcs.size() != manifest.getAsJsonObject("counts").get("npcs").getAsInt()) throw new IOException("NPC inventory count mismatch");
    }

    static FlashNpcBundle bundled() throws IOException {
        InputStream stream = FlashNpcBundle.class.getResourceAsStream("/migrations/flashnpcs-city-v1.zip");
        if (stream == null) throw new IOException("Verified NPC migration data missing from BlockMigrator JAR");
        return new FlashNpcBundle(stream);
    }
    static CompoundTag source(CompoundTag npc) { return npc.getCompound("NeoForgeData").getCompound("crimeadditions:flashnpc").getCompound("source"); }
    static CompoundTag nbt(byte[] bytes) throws IOException {
        if (bytes == null) throw new IOException("Missing NPC NBT");
        try (DataInputStream data = new DataInputStream(new ByteArrayInputStream(bytes))) {
            CompoundTag tag = NbtIo.read(data, NbtAccounter.create(64L * 1024 * 1024));
            if (data.read() != -1) throw new IOException("Trailing NPC NBT");
            return tag;
        }
    }
}
