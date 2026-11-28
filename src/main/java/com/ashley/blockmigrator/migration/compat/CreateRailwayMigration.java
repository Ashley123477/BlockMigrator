package com.ashley.blockmigrator.migration.compat;

import com.google.gson.*;
import java.util.*;
import net.minecraft.nbt.*;

/** Create renamed the station/observer link keys; its reader does not accept the old names. */
public final class CreateRailwayMigration {
    private CreateRailwayMigration() {}
    public record Result(CompoundTag tag, Map<String,String> outcomes) {}

    public static Result convert(CompoundTag original, JsonArray recovery) {
        var copy=original.copy();var outcomes=new LinkedHashMap<String,String>();
        var data=copy.getCompound("data");var dimensions=data.getList("DimensionPalette",10);
        var known=new HashMap<String,JsonObject>();
        for(var raw:recovery) {
            var row=raw.getAsJsonObject();String key=row.get("type").getAsString()+"/"+row.get("id").getAsString();
            if(known.putIfAbsent(key,row)!=null)throw new IllegalArgumentException("Duplicate railway recovery ID "+key);
        }
        for(Tag raw:data.getList("RailGraphs",10)) {
            var points=((CompoundTag)raw).getCompound("Points");
            for(String type:List.of("create:station","create:observer"))for(Tag p:points.getList(type,10)) {
                var point=(CompoundTag)p;
                if(!point.hasUUID("Id"))throw new IllegalArgumentException("Railway link has no UUID");
                String key=type+"/"+point.getUUID("Id");String outcome="current_link_preserved";
                // Preserve any explicit modern link, including a deliberate origin position.
                if(!point.contains("BlockEntityPos")&&point.contains("TilePos")) {
                    int[] pos=position(point.get("TilePos"));int dim=point.getInt("TileDimension");
                    if(!point.contains("TileDimension",99)||dim<0||dim>=dimensions.size())throw new IllegalArgumentException("Invalid legacy railway dimension "+key);
                    point.putIntArray("BlockEntityPos",pos);point.putInt("BlockEntityDimension",dim);
                    outcome="legacy_link_converted";
                } else if(point.contains("BlockEntityPos")&&Arrays.equals(position(point.get("BlockEntityPos")),new int[3])) {
                    var row=known.get(key);
                    if(row!=null&&sameEdge(point,row,dimensions)) {
                        int dim=dimensionIndex(dimensions,row.get("dimension").getAsString());
                        if(dim<0)throw new IllegalArgumentException("Recovery dimension missing from railway palette "+key);
                        point.putIntArray("BlockEntityPos",ints(row.getAsJsonArray("position")));
                        point.putInt("BlockEntityDimension",dim);outcome="verified_origin_link_recovered";
                    } else outcome="unverified_origin_preserved";
                }
                if(outcomes.putIfAbsent(key,outcome)!=null)throw new IllegalArgumentException("Duplicate saved railway link "+key);
            }
        }
        return new Result(copy,Collections.unmodifiableMap(outcomes));
    }
    static int[] position(Tag tag) {
        if(tag instanceof IntArrayTag a&&a.getAsIntArray().length==3)return a.getAsIntArray();
        if(tag instanceof CompoundTag c&&c.contains("X",99)&&c.contains("Y",99)&&c.contains("Z",99))return new int[]{c.getInt("X"),c.getInt("Y"),c.getInt("Z")};
        throw new IllegalArgumentException("Invalid railway block position");
    }
    private static int[] ints(JsonArray array) {if(array.size()!=3)throw new IllegalArgumentException("Invalid recovery position");return new int[]{array.get(0).getAsInt(),array.get(1).getAsInt(),array.get(2).getAsInt()};}
    private static int dimensionIndex(ListTag dims,String id) {for(int i=0;i<dims.size();i++)if(dims.getCompound(i).getString("Id").equals(id))return i;return -1;}
    private static boolean sameEdge(CompoundTag point,JsonObject row,ListTag dims) {
        if(Double.compare(point.getDouble("Position"),row.get("distance").getAsDouble())!=0)return false;
        var edges=point.getList("Edge",10);var expected=row.getAsJsonArray("edge");if(edges.size()!=2||expected.size()!=2)return false;
        for(int i=0;i<2;i++) {
            var edge=edges.getCompound(i);var old=expected.get(i).getAsJsonObject();int dim=edge.getInt("D");
            if(!edge.contains("D",99)||dim<0||dim>=dims.size()||!dims.getCompound(dim).getString("Id").equals(old.get("dimension").getAsString()))return false;
            Tag pos=edge.contains("Pos")?edge.get("Pos"):edge;
            if(!Arrays.equals(position(pos),ints(old.getAsJsonArray("position"))))return false;
        }
        return true;
    }
}
