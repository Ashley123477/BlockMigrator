package com.ashley.blockmigrator.migration.compat;

import java.util.List;
import net.minecraft.nbt.*;

/** Converts the observed unfiltered advanced sewer endpoints to Mekanism's saved side modes. */
final class PipezMigration {
    private PipezMigration() {}
    static int[] sides(CompoundTag e,String key) {
        if(e.contains(key,Tag.TAG_BYTE_ARRAY)) {
            byte[] bytes=e.getByteArray(key);int[] values=new int[bytes.length];
            for(int i=0;i<bytes.length;i++)values[i]=bytes[i];return values;
        }
        if(e.contains(key,Tag.TAG_INT_ARRAY))return e.getIntArray(key);
        if(e.contains(key,Tag.TAG_LIST)) {
            var list=e.getList(key,Tag.TAG_BYTE);
            if(list.getElementType()!=Tag.TAG_BYTE || list.size()!=6)
                throw new IllegalArgumentException("Pipez requires six byte side flags: "+key);
            int[] values=new int[6];for(int i=0;i<6;i++)values[i]=((ByteTag)list.get(i)).getAsByte();
            return values;
        }
        throw new IllegalArgumentException("Unsupported Pipez side representation: "+key);
    }
    static void validate(CompoundTag e) {
        for(String key:List.of("ExtractingSides","DisconnectedSides")) {
            int[] sides=sides(e,key);
            if(sides.length!=6)throw new IllegalArgumentException("Pipez requires six saved sides");
            for(int value:sides)if(value!=0&&value!=1)throw new IllegalArgumentException("Invalid Pipez side value");
        }
        for(Tag raw:e.getList("Upgrades",Tag.TAG_COMPOUND)) {
            var upgrade=(CompoundTag)raw;
            if(!upgrade.getString("id").equals("pipez:advanced_upgrade") || upgrade.contains("tag") || upgrade.contains("components"))
                throw new IllegalArgumentException("Pipez tier/filter configuration needs manual translation");
        }
        if(e.contains("Filters") || e.contains("Filter") || e.contains("Fluid") || e.contains("Tank"))
            throw new IllegalArgumentException("Untranslated Pipez filter/fluid data");
    }
    static void convert(CompoundTag e,List<String> warnings) {
        validate(e);e.put("blockmigrator:legacy_pipez",e.copy());
        int[] extracting=sides(e,"ExtractingSides"),disconnected=sides(e,"DisconnectedSides"),connection=new int[6];
        for(int i=0;i<6;i++)connection[i]=disconnected[i]==1?3:extracting[i]==1?2:0;
        e.putIntArray("connection",connection);e.putBoolean("redstone",false);
        e.putString("id","mekanism:advanced_mechanical_pipe");
        // The installed upgrade is represented by the approved advanced pipe tier.
        // Keep its complete stack/configuration in legacy_pipez, not a fictitious
        // inventory on a Mekanism transmitter that has no upgrade slots.
        e.remove("Upgrades");e.remove("ExtractingSides");e.remove("DisconnectedSides");
        warnings.add("Pipez endpoint at "+e.getInt("x")+","+e.getInt("y")+","+e.getInt("z")
                +": side modes preserved; Mekanism capacity/throughput differs from Pipez; verify pump supply before use");
    }
}
