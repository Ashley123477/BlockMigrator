package com.ashley.crimeadditions.compat;

import com.google.gson.JsonParser;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** Bounded, verified image data. No client classes, extraction, or remote downloads. */
public final class FlashNpcSkinData {
    public static final int MAX_PACK=524288, MAX_IMAGE=131072, MAX_ASSETS=256;
    public record Asset(String url,String hash,byte[] png) {}
    private FlashNpcSkinData() {}
    public static List<Asset> readFolder(Path folder)throws Exception {
        var manifest=JsonParser.parseString(new String(readFile(folder.resolve("manifest.json"),MAX_PACK),java.nio.charset.StandardCharsets.UTF_8)).getAsJsonArray();
        if(manifest.size()>MAX_ASSETS-1)throw new IOException("Too many archived NPC skins");
        List<Asset> assets=new ArrayList<>();
        for(var entry:manifest) {
            var row=entry.getAsJsonObject();String hash=row.get("sha256").getAsString();
            if(!hash.matches("[0-9a-f]{64}"))throw new IOException("Invalid skin hash");
            assets.add(new Asset(row.get("url").getAsString(),hash,readFile(folder.resolve(hash+".png"),MAX_IMAGE)));
        }
        var fallback=JsonParser.parseString(new String(readFile(folder.resolve("fallback.json"),4096),java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
        assets.add(new Asset("",fallback.get("sha256").getAsString(),readFile(folder.resolve("source-steve.png"),MAX_IMAGE)));
        validate(assets);return List.copyOf(assets);
    }
    private static byte[] readFile(Path path,int maximum)throws IOException {
        if(!Files.isRegularFile(path)||Files.size(path)>maximum)throw new IOException("Missing/oversized skin file: "+path);
        try(var input=Files.newInputStream(path)) {
            byte[] raw=input.readNBytes(maximum+1);
            if(raw.length>maximum)throw new IOException("Skin file exceeds limit");return raw;
        }
    }
    public static void validate(List<Asset> assets)throws Exception {
        if(assets.isEmpty()||assets.size()>MAX_ASSETS)throw new IOException("Invalid skin asset count");
        Set<String> urls=new HashSet<>();int total=0;boolean fallback=false;
        for(var asset:assets) {
            if(asset.url==null||asset.url.length()>4096||!urls.add(asset.url))throw new IOException("Invalid/duplicate skin URL");
            if(asset.hash==null||!asset.hash.matches("[0-9a-f]{64}"))throw new IOException("Invalid skin hash");
            byte[] raw=asset.png;
            if(raw==null||raw.length<33||raw.length>MAX_IMAGE||(total+=raw.length)>MAX_PACK)throw new IOException("Invalid skin image size");
            if(!HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw)).equals(asset.hash))throw new IOException("Skin recovery hash mismatch");
            var header=ByteBuffer.wrap(raw);
            if(header.getLong()!=0x89504e470d0a1a0aL||header.getInt()!=13||header.getInt()!=0x49484452)throw new IOException("Skin is not a PNG");
            int width=header.getInt(),height=header.getInt();
            if(width!=64||(height!=32&&height!=64))throw new IOException("Unsupported NPC skin dimensions");
            if(asset.url.isEmpty()) {fallback=true;if(height!=64)throw new IOException("Fallback must be 64x64");}
        }
        if(!fallback)throw new IOException("Missing source fallback skin");
    }
    public static byte[] encode(List<Asset> assets)throws Exception {
        validate(assets);var bytes=new ByteArrayOutputStream();
        try(var out=new DataOutputStream(bytes)) {
            out.writeInt(1);out.writeInt(assets.size());
            for(var asset:assets){out.writeUTF(asset.url);out.writeUTF(asset.hash);out.writeInt(asset.png.length);out.write(asset.png);}
        }
        if(bytes.size()>MAX_PACK)throw new IOException("NPC skin pack exceeds packet limit");return bytes.toByteArray();
    }
    public static List<Asset> decode(byte[] raw)throws Exception {
        if(raw.length>MAX_PACK)throw new IOException("NPC skin pack exceeds packet limit");
        List<Asset> assets=new ArrayList<>();
        try(var input=new DataInputStream(new ByteArrayInputStream(raw))) {
            if(input.readInt()!=1)throw new IOException("Unknown NPC skin format");
            int count=input.readInt();if(count<1||count>MAX_ASSETS)throw new IOException("Invalid skin asset count");
            for(int i=0;i<count;i++) {
                String url=input.readUTF(),hash=input.readUTF();int length=input.readInt();
                if(length<33||length>MAX_IMAGE||length>input.available())throw new IOException("Invalid skin record length");
                assets.add(new Asset(url,hash,input.readNBytes(length)));
            }
            if(input.available()!=0)throw new IOException("Trailing NPC skin data");
        }
        validate(assets);return List.copyOf(assets);
    }
}
