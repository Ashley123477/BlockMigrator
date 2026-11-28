package com.ashley.blockmigrator.migration.compat;

import com.ashley.crimeadditions.compat.FlashNpcSkinData;
import com.ashley.crimeadditions.compat.FlashNpcNetwork;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FlashNpcSkinTransferTest {
    static final Path ARCHIVE=Path.of("outputs/flashnpc-migration-20261007/client/flashnpc-skins");
    static List<FlashNpcSkinData.Asset> assets()throws Exception{return FlashNpcSkinData.readFolder(ARCHIVE);}
    static String hash(byte[] raw)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw));}
    @Test void completeArchiveSurvivesActualPayloadCodec()throws Exception {
        var expected=assets();byte[] raw=FlashNpcSkinData.encode(expected);
        var buffer=new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
        try {
            FlashNpcNetwork.SkinPack.CODEC.encode(buffer,new FlashNpcNetwork.SkinPack(raw));
            var actual=FlashNpcSkinData.decode(FlashNpcNetwork.SkinPack.CODEC.decode(buffer).data());
            assertEquals(121,actual.size());assertEquals(0,buffer.readableBytes());
            for(int i=0;i<expected.size();i++){assertEquals(expected.get(i).url(),actual.get(i).url());assertEquals(expected.get(i).hash(),actual.get(i).hash());assertArrayEquals(expected.get(i).png(),actual.get(i).png());}
        }finally{buffer.release();}
    }
    @Test void detectsChangedSkinBytes()throws Exception {
        var a=new ArrayList<>(assets());var first=a.getFirst();byte[] changed=first.png().clone();changed[changed.length-1]^=1;
        a.set(0,new FlashNpcSkinData.Asset(first.url(),first.hash(),changed));
        assertThrows(IOException.class,()->FlashNpcSkinData.encode(a));
    }
    @Test void refusesDuplicateUrlAndMissingFallback()throws Exception {
        var duplicates=new ArrayList<>(assets());duplicates.add(duplicates.getFirst());assertThrows(IOException.class,()->FlashNpcSkinData.encode(duplicates));
        var noFallback=new ArrayList<>(assets());noFallback.removeLast();
        assertThrows(IOException.class,()->FlashNpcSkinData.encode(noFallback));
    }
    @Test void validatesDimensionsBeforeAllocatingAnImage()throws Exception {
        var a=new ArrayList<>(assets());var first=a.getFirst();byte[] invalid=first.png().clone();ByteBuffer.wrap(invalid).putInt(16,Integer.MAX_VALUE);
        a.set(0,new FlashNpcSkinData.Asset(first.url(),hash(invalid),invalid));assertThrows(IOException.class,()->FlashNpcSkinData.encode(a));
    }
    @Test void refusesTruncationAndTrailingData()throws Exception {
        byte[] raw=FlashNpcSkinData.encode(assets());
        assertThrows(IOException.class,()->FlashNpcSkinData.decode(Arrays.copyOf(raw,raw.length-1)));
        assertThrows(IOException.class,()->FlashNpcSkinData.decode(Arrays.copyOf(raw,raw.length+1)));
    }
    @Test void refusesCountAndRecordAllocationAttacks()throws Exception {
        var bytes=new ByteArrayOutputStream();var out=new DataOutputStream(bytes);
        out.writeInt(1);out.writeInt(Integer.MAX_VALUE);assertThrows(IOException.class,()->FlashNpcSkinData.decode(bytes.toByteArray()));
        bytes.reset();out.writeInt(1);out.writeInt(1);out.writeUTF("url");out.writeUTF("0".repeat(64));out.writeInt(Integer.MAX_VALUE);
        assertThrows(IOException.class,()->FlashNpcSkinData.decode(bytes.toByteArray()));
    }
    @Test void wireCodecRefusesOversizedPacketsBeforeAllocation() {
        var buffer=new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
        try{buffer.writeVarInt(FlashNpcSkinData.MAX_PACK+1);assertThrows(Exception.class,()->FlashNpcNetwork.SkinPack.CODEC.decode(buffer));}
        finally{buffer.release();}
    }
}
