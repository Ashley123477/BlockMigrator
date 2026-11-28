package com.ashley.blockmigrator.migration.compat;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.chunk.storage.RegionFileVersion;

/** Reads without opening Minecraft region storage; changes append records to a staged copy. */
final class GeometryRegion {
    final Path path;
    final byte[] original;
    final Map<Integer, CompoundTag> chunks = new TreeMap<>();
    final Map<Path, byte[]> externalOriginals = new LinkedHashMap<>();
    final Map<Integer, CompoundTag> changes = new TreeMap<>();
    final int regionX, regionZ;

    GeometryRegion(Path path) throws IOException {
        this(path,null);
    }

    GeometryRegion(Path path,Set<Integer> selectedSlots) throws IOException {
        this.path = path;
        String[] parts = path.getFileName().toString().split("\\.");
        if (parts.length != 4 || !parts[0].equals("r") || !parts[3].equals("mca"))
            throw new IOException("Invalid entity region filename: " + path);
        try { regionX = Integer.parseInt(parts[1]); regionZ = Integer.parseInt(parts[2]); }
        catch (NumberFormatException ex) { throw new IOException("Invalid entity region coordinates", ex); }
        original = Files.exists(path, LinkOption.NOFOLLOW_LINKS) ? GeometryTransaction.readSafe(path) : new byte[8192];
        // Minecraft/C2ME may leave a newly opened empty region with zero bytes (or
        // one zero header sector). Preserve its exact preimage, but read an empty header.
        if (original.length < 8192 && !((original.length == 0 || original.length == 4096) && Arrays.equals(original,new byte[original.length])))
            throw new IOException("Truncated entity region: " + path);
        BitSet allocated = new BitSet(); allocated.set(0, 2);
        ByteBuffer header = ByteBuffer.wrap(original.length>=8192?original:Arrays.copyOf(original,8192));
        for (int slot = 0; slot < 1024; slot++) {
            int location = header.getInt(slot * 4), offset = location >>> 8, sectors = location & 255;
            if (location == 0) continue;
            long start = (long) offset * 4096;
            // A complete final record need not have its unused sector padding on disk.
            // Bound the actual length-prefixed record, rather than demanding padding.
            if (offset < 2 || sectors == 0 || start + 5L > original.length)
                throw new IOException("Invalid region allocation: " + path + "/" + slot);
            if (allocated.nextSetBit(offset) >= 0 && allocated.nextSetBit(offset) < offset + sectors)
                throw new IOException("Overlapping region allocations: " + path);
            allocated.set(offset, offset + sectors);
            int length = header.getInt((int) start);
            if (length < 1 || length + 4L > sectors * 4096L || start + length + 4L > original.length)
                throw new IOException("Invalid region record length: " + path + "/" + slot);
            int codec = original[(int) start + 4] & 255;
            // Untouched records remain byte-for-byte in the staged region. Only decode
            // source-proven chunks needed by this repair, keeping startup memory bounded.
            if(selectedSlots!=null&&!selectedSlots.contains(slot))continue;
            byte[] packed;
            if ((codec & 128) != 0) {
                if (length != 1) throw new IOException("Invalid external region stub: " + path);
                Path external = path.getParent().resolve("c." + chunkX(slot) + "." + chunkZ(slot) + ".mcc");
                packed = GeometryTransaction.readSafe(external); externalOriginals.put(external, packed);
                codec &= 127;
            } else packed = Arrays.copyOfRange(original, (int) start + 5, (int) start + 4 + length);
            RegionFileVersion version = RegionFileVersion.fromId(codec);
            if (version == null || codec == 127) throw new IOException("Unsupported region compression " + codec);
            try (InputStream input = version.wrap(new ByteArrayInputStream(packed));
                 DataInputStream data = new DataInputStream(input)) {
                CompoundTag tag = NbtIo.read(data, NbtAccounter.create(64L * 1024 * 1024));
                if (data.read() != -1) throw new IOException("Trailing block chunk NBT: " + path);
                if (!tag.contains("xPos",3)||!tag.contains("zPos",3)||tag.getInt("xPos")!=chunkX(slot)||tag.getInt("zPos")!=chunkZ(slot))
                    throw new IOException("Block chunk position disagrees with region slot: "+path+"/"+slot);
                chunks.put(slot, tag);
            }
        }
    }

    int chunkX(int slot) { return regionX * 32 + slot % 32; }
    int chunkZ(int slot) { return regionZ * 32 + slot / 32; }

    /** Returns whole-file replacements, including external payloads when necessary. */
    Map<Path, byte[]> replacements() throws IOException {
        Map<Path, byte[]> result = new LinkedHashMap<>();
        if (changes.isEmpty()) return result;
        ByteArrayOutputStream output = new ByteArrayOutputStream(); output.write(Arrays.copyOf(original,Math.max(8192,original.length)));
        output.write(new byte[(4096 - original.length % 4096) % 4096]);
        byte[] header = Arrays.copyOf(original, 8192);
        for (var entry : changes.entrySet()) {
            int slot = entry.getKey();
            ByteArrayOutputStream packed = new ByteArrayOutputStream();
            try (DataOutputStream data = new DataOutputStream(RegionFileVersion.VERSION_DEFLATE.wrap(packed))) {
                NbtIo.write(entry.getValue(), data);
            }
            byte[] payload = packed.toByteArray();
            int sectors = (payload.length + 5 + 4095) / 4096;
            int offset = output.size() / 4096;
            if (offset > 0xffffff) throw new IOException("Region too large: " + path);
            boolean external = sectors > 255;
            if (external) sectors = 1;
            ByteBuffer.wrap(header).putInt(slot * 4, offset << 8 | sectors);
            ByteBuffer.wrap(header).putInt(4096 + slot * 4, (int) (System.currentTimeMillis() / 1000));
            DataOutputStream data = new DataOutputStream(output);
            data.writeInt(external ? 1 : payload.length + 1);
            data.writeByte(external ? 130 : 2);
            if (external) result.put(path.getParent().resolve("c." + chunkX(slot) + "." + chunkZ(slot) + ".mcc"), payload);
            else data.write(payload);
            output.write(new byte[sectors * 4096 - (external ? 5 : payload.length + 5)]);
        }
        byte[] rewritten = output.toByteArray(); System.arraycopy(header, 0, rewritten, 0, header.length);
        result.put(path, rewritten);
        return result;
    }
}
