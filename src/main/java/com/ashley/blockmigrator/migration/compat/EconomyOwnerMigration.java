package com.ashley.blockmigrator.migration.compat;

import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.nbt.CompoundTag;
import com.google.gson.JsonParser;

/** Verified old server identity records only; never fabricates offline UUIDs or changes an existing owner. */
final class EconomyOwnerMigration {
    private EconomyOwnerMigration() {}
    private static final Map<String,UUID> VERIFIED=load();
    private static Map<String,UUID> load() {
        var result=new HashMap<String,UUID>();
        try(var input=EconomyOwnerMigration.class.getResourceAsStream("/verified_economy_owners.json")) {
            if(input==null)throw new IllegalStateException("Missing verified owner identities");
            var json=JsonParser.parseReader(new java.io.InputStreamReader(input,StandardCharsets.UTF_8)).getAsJsonObject();
            json.entrySet().forEach(e -> result.put(e.getKey().toLowerCase(Locale.ROOT),UUID.fromString(e.getValue().getAsString())));
        }catch(java.io.IOException failure){throw new IllegalStateException(failure);}
        return Map.copyOf(result);
    }
    static boolean convert(CompoundTag entity) {
        var security=entity.getCompound("Security").copy();
        UUID owner=entity.hasUUID("OwnerID")?entity.getUUID("OwnerID")
                :security.hasUUID("OwnerID")?security.getUUID("OwnerID")
                :entity.hasUUID("OwnerUUID")?entity.getUUID("OwnerUUID"):null;
        String name=entity.getString("OwnerName");if(name.isEmpty())name=security.getString("OwnerName");
        if(owner==null)owner=VERIFIED.get(name.toLowerCase(Locale.ROOT));
        if(owner==null)return false;
        var before=entity.copy();
        if(!entity.hasUUID("OwnerID"))entity.putUUID("OwnerID",owner);
        if(!entity.hasUUID("OwnerUUID"))entity.putUUID("OwnerUUID",owner);
        if(!entity.contains("OwnerName"))entity.putString("OwnerName",name);
        if(!security.hasUUID("OwnerID"))security.putUUID("OwnerID",owner);
        if(!security.contains("OwnerName"))security.putString("OwnerName",name);
        entity.put("Security",security);
        return !entity.equals(before);
    }
}
