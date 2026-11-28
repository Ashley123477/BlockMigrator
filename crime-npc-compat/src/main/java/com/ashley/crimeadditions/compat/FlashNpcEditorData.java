package com.ashley.crimeadditions.compat;

import com.google.gson.*;
import java.io.*;
import java.util.*;
import net.minecraft.nbt.*;

/** Bounded editable view. The immutable source/recovery record is never accepted from a client. */
public final class FlashNpcEditorData {
    public static final int MAX_BYTES=512*1024, MAX_GRAPH=256*1024;
    public static final List<String> ACTIONS=List.of("", "close", "openTrades", "moveToDialogue", "moveOnFTBQuest", "moveOnScoreboard", "complete", "setScoreboard", "addScoreboard", "setblock", "tpLocation");
    public static final List<String> FLAGS=List.of("dialogueEnabled","tradesEnabled","legacyAI","returnOrigin","playerDamage","legacyDamage","legacySounds","legacyDrops");
    public static final List<String> POSES=List.of("source","standing","sitting","crouching","native");
    public static final List<String> MODES=List.of("migrated","native","disabled");
    public static String graphText(CompoundTag marker){return marker.contains("graph",Tag.TAG_BYTE_ARRAY)?new String(marker.getByteArray("graph"),java.nio.charset.StandardCharsets.UTF_8):marker.getString("graph");}
    public static CompoundTag settings(CompoundTag marker) {
        var s=marker.getCompound("settings").copy();
        for(String f:FLAGS)if(!s.contains(f))s.putBoolean(f,!f.equals("playerDamage"));
        if(!s.contains("interactionMode"))s.putString("interactionMode","migrated");
        if(!s.contains("pose"))s.putString("pose","source");
        if(!s.contains("movementSpeed"))s.putDouble("movementSpeed",0.2);
        if(!s.contains("stepHeight"))s.putDouble("stepHeight",0.6);
        if(!s.contains("lookRange"))s.putDouble("lookRange",8);
        if(!s.contains("returnInterval"))s.putInt("returnInterval",300);
        var origin=marker.contains("activeOrigin")?marker.getCompound("activeOrigin"):marker.getCompound("source").getCompound("origin");
        for(String axis:List.of("X","Y","Z"))if(!s.contains("origin"+axis))s.putInt("origin"+axis,origin.getInt(axis));
        return s;
    }
    public static CompoundTag snapshot(CompoundTag marker) {
        var out=new CompoundTag();out.put("settings",settings(marker));out.putString("graph",graphText(marker));
        out.put("trades",marker.getList("trades",Tag.TAG_COMPOUND).copy());out.putInt("textColor",marker.getInt("textColor"));return out;
    }
    public static boolean flag(CompoundTag marker,String key){return marker.getCompound("settings").contains(key)?marker.getCompound("settings").getBoolean(key):!key.equals("playerDamage");}
    public static String mode(CompoundTag marker){var s=marker.getCompound("settings");return s.contains("interactionMode")?s.getString("interactionMode"):"migrated";}
    public static String action(JsonObject node){return node.get("function").getAsString().split("::",2)[0];}
    public static String[] arguments(JsonObject node){
        if(node.has("arguments")){var a=node.getAsJsonArray("arguments");String[] result=new String[a.size()];for(int i=0;i<a.size();i++)result[i]=a.get(i).getAsString();return result;}
        String[] split=node.get("function").getAsString().split("::",2);return split.length==1?new String[0]:split[1].split(",",-1);
    }
    public static String target(JsonObject graph,String reference){return reference.startsWith("@key:")?reference.substring(5):graph.getAsJsonObject("names").has(reference)?graph.getAsJsonObject("names").get(reference).getAsString():null;}
    public static JsonObject graph(String raw) {
        require(raw.length()<=MAX_GRAPH,"Dialogue is too large");var g=JsonParser.parseString(raw).getAsJsonObject();
        var nodes=g.getAsJsonObject("nodes");var names=g.getAsJsonObject("names");require(nodes!=null&&names!=null&&nodes.size()>0&&nodes.size()<=512&&names.size()<=2048,"Dialogue must contain 1–512 nodes and at most 2048 aliases");
        if(!g.has("init")){
            var roots=nodes.entrySet().stream().filter(e->e.getValue().getAsJsonObject().has("top")&&e.getValue().getAsJsonObject().get("top").getAsBoolean()).map(Map.Entry::getKey).toList();
            require(roots.size()==1,"Choose an initial dialogue node");g.addProperty("init",roots.getFirst());
        }
        require(nodes.has(string(g,"init",160)),"Initial dialogue node is missing");
        for(var alias:names.entrySet())require(nodes.has(alias.getValue().getAsString()),"Dangling dialogue name: "+alias.getKey());
        for(var entry:nodes.entrySet()) {
            var n=entry.getValue().getAsJsonObject();require(entry.getKey().length()<=160&&!entry.getKey().isEmpty(),"Invalid node key");
            require(string(n,"key",160).equals(entry.getKey()),"Node key differs from its record");string(n,"name",160);string(n,"text",16384);string(n,"response",16384);
            String type=action(n);require(ACTIONS.contains(type),"Unsupported action: "+type);String[] a=arguments(n);
            for(String value:a)require(value.length()<=2048&&!value.contains("\n")&&!value.contains("\r")&&!value.contains("\u0000"),"Invalid action argument");
            int[] arity=switch(type){case "","close","openTrades"->new int[]{0};case "moveToDialogue"->new int[]{1};case "complete"->new int[]{0,1};case "moveOnFTBQuest","tpLocation"->new int[]{3};case "moveOnScoreboard"->new int[]{5};case "setScoreboard","addScoreboard"->new int[]{2};case "setblock"->new int[]{4,5};default->new int[0];};
            require(Arrays.stream(arity).anyMatch(x->x==a.length),"Incorrect argument count for "+type);
            if(type.equals("moveToDialogue"))checkTarget(g,a[0]);
            if(type.equals("moveOnFTBQuest")){token(a[0],"Quest ID");checkTarget(g,a[1]);checkTarget(g,a[2]);}
            if(type.equals("complete")&&a.length>0)token(a[0],"Quest ID");
            if(type.equals("moveOnScoreboard")){objective(a[0]);Integer.parseInt(a[1]);require(List.of("min","max","exact").contains(a[2]),"Score comparison must be min, max or exact");checkTarget(g,a[3]);checkTarget(g,a[4]);}
            if(type.equals("setScoreboard")||type.equals("addScoreboard")){objective(a[0]);Integer.parseInt(a[1]);}
            if(type.equals("tpLocation")||type.equals("setblock")){
                for(int i=0;i<3;i++)require(a[i].matches("(?:[~^](?:[-+]?\\d+(?:\\.\\d+)?)?|[-+]?\\d+(?:\\.\\d+)?)"),"Invalid coordinate: "+a[i]);
                int local=0;for(int i=0;i<3;i++)if(a[i].startsWith("^"))local++;require(local==0||local==3,"Local coordinates must use ^ for all three axes");
                if(type.equals("setblock")){require(a[3].matches("[a-z0-9_.-]+:[a-z0-9_./-]+(?:\\[[a-z0-9_=,.-]+\\])?"),"Invalid block ID/state");if(a.length==5)require(List.of("replace","destroy","keep").contains(a[4]),"Invalid setblock mode");}
            }
            var children=n.getAsJsonArray("children");require(children!=null&&children.size()<=6,"A node supports at most six choices");
            Set<String> seen=new HashSet<>();for(var child:children){String key=child.getAsString();require(nodes.has(key)&&seen.add(key),"Missing or duplicate choice: "+key);}
        }
        // Choice loops are valid; an automatic transition loop cannot be clicked out of.
        var lengths=new HashMap<String,Integer>();for(String key:nodes.keySet())checkAutomatic(g,key,new HashSet<>(),0,lengths);
        return g;
    }
    private static int checkAutomatic(JsonObject g,String key,Set<String> path,int depth,Map<String,Integer> lengths){
        require(depth<=64&&path.add(key),"Automatic dialogue transition cycle/chain exceeds 64");
        if(lengths.containsKey(key)){int length=lengths.get(key);require(depth+length<=65,"Automatic transition chain exceeds 64");path.remove(key);return length;}
        var n=g.getAsJsonObject("nodes").getAsJsonObject(key);var a=arguments(n);
        var targets=switch(action(n)){case "moveToDialogue"->List.of(a[0]);case "moveOnFTBQuest"->List.of(a[1],a[2]);case "moveOnScoreboard"->List.of(a[3],a[4]);default->List.<String>of();};
        int length=1;for(String ref:targets)length=Math.max(length,1+checkAutomatic(g,target(g,ref),path,depth+1,lengths));path.remove(key);lengths.put(key,length);return length;
    }
    public static CompoundTag validate(CompoundTag input) {
        require(input.getAllKeys().equals(Set.of("settings","graph","trades","textColor")),"Unexpected editable fields");
        require(input.contains("settings",Tag.TAG_COMPOUND)&&input.contains("graph",Tag.TAG_STRING)&&input.contains("trades",Tag.TAG_LIST)&&input.contains("textColor",Tag.TAG_INT),"Incorrect editor field types");
        var out=input.copy();String raw=input.getString("graph");if(!raw.isEmpty())out.putString("graph",graph(raw).toString());
        require(input.getInt("textColor")>=0&&input.getInt("textColor")<=0xffffff,"Dialogue colour must be an RGB hex value");
        var s=input.getCompound("settings");var keys=new HashSet<>(FLAGS);keys.addAll(List.of("interactionMode","pose","movementSpeed","stepHeight","lookRange","returnInterval","originX","originY","originZ"));
        require(s.getAllKeys().equals(keys),"Unknown or missing behaviour settings");
        for(String f:FLAGS)require(s.contains(f,Tag.TAG_BYTE)&&(s.getByte(f)==0||s.getByte(f)==1),"Invalid boolean: "+f);
        require(MODES.contains(s.getString("interactionMode"))&&POSES.contains(s.getString("pose")),"Invalid interaction mode/pose");
        bound(s,"movementSpeed",0,2);bound(s,"stepHeight",0,4);bound(s,"lookRange",0,64);
        require(s.contains("interactionMode",Tag.TAG_STRING)&&s.contains("pose",Tag.TAG_STRING),"Invalid mode/pose type");
        require(s.contains("returnInterval",Tag.TAG_INT)&&s.getInt("returnInterval")>=1&&s.getInt("returnInterval")<=72000,"Return interval must be 1–72000 ticks");
        for(String axis:List.of("X","Y","Z"))require(s.contains("origin"+axis,Tag.TAG_INT)&&Math.abs((long)s.getInt("origin"+axis))<=30000000,"Invalid origin coordinate");
        var rawTrades=(ListTag)input.get("trades");require(rawTrades.isEmpty()||rawTrades.getElementType()==Tag.TAG_COMPOUND,"Trade rows must be compounds");
        var trades=input.getList("trades",Tag.TAG_COMPOUND);require(trades.size()<=256,"At most 256 trade rows are supported");
        for(int i=0;i<trades.size();i++)for(String field:trades.getCompound(i).getAllKeys())require(List.of("buyA","buyB","buyC","sellA","sellB","sellC").contains(field)&&trades.getCompound(i).contains(field,Tag.TAG_COMPOUND),"Unknown trade field: "+field);
        return out;
    }
    public static CompoundTag wire(CompoundTag data){var result=data.copy();if(result.contains("graph",Tag.TAG_STRING))result.putByteArray("graph",result.getString("graph").getBytes(java.nio.charset.StandardCharsets.UTF_8));return result;}
    public static byte[] encode(CompoundTag data)throws IOException{var b=new ByteArrayOutputStream();try(var stream=new DataOutputStream(b)){NbtIo.write(wire(data),stream);}require(b.size()<=MAX_BYTES,"Editor data is too large");return b.toByteArray();}
    public static CompoundTag decode(byte[] bytes)throws IOException{require(bytes.length<=MAX_BYTES,"Editor data is too large");try(var in=new DataInputStream(new ByteArrayInputStream(bytes))){var result=NbtIo.read(in,NbtAccounter.create(MAX_BYTES));require(in.available()==0,"Trailing editor data");if(result.contains("graph",Tag.TAG_BYTE_ARRAY)){String text=java.nio.charset.StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(result.getByteArray("graph"))).toString();result.putString("graph",text);}return result;}}
    private static void bound(CompoundTag s,String key,double min,double max){double value=s.getDouble(key);require(s.contains(key,Tag.TAG_DOUBLE)&&Double.isFinite(value)&&value>=min&&value<=max,"Invalid "+key+" ("+min+"–"+max+")");}
    private static String string(JsonObject n,String key,int max){require(n.has(key)&&n.get(key).isJsonPrimitive()&&n.get(key).getAsJsonPrimitive().isString(),"Missing text: "+key);String s=n.get(key).getAsString();require(s.length()<=max&&!s.contains("\u0000"),"Text is too long: "+key);return s;}
    private static void objective(String value){require(value.matches("[A-Za-z0-9_.:+-]{1,128}"),"Invalid scoreboard objective");}
    private static void token(String value,String label){require(value.matches("[A-Za-z0-9_.:#-]{1,128}"),"Invalid "+label);}
    private static void checkTarget(JsonObject g,String ref){require(target(g,ref)!=null&&g.getAsJsonObject("nodes").has(target(g,ref)),"Missing branch target: "+ref);}
    public static void require(boolean ok,String error){if(!ok)throw new IllegalArgumentException(error);}
}
