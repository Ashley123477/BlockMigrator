package com.ashley.crimeadditions.compat;

import com.google.gson.*;
import java.util.*;

/** Read-only conversation topology and descriptions. Preview never runs server actions. */
public final class FlashNpcDialogueView {
    public record Edge(String target,String label,boolean automatic) {}
    public record Row(String key,int depth,String via,boolean reference) {}
    public static boolean automatic(JsonObject node){return List.of("moveToDialogue","moveOnScoreboard","moveOnFTBQuest").contains(FlashNpcEditorData.action(node));}
    public static boolean gate(JsonObject node){return automatic(node)&&node.get("text").getAsString().isBlank()&&node.get("response").getAsString().isBlank();}
    public static String comparison(String value){return switch(value){case "min"->">=";case "max"->"<=";default->"=";};}
    public static String action(JsonObject node){var a=FlashNpcEditorData.arguments(node);return switch(FlashNpcEditorData.action(node)){
        case ""->"No action";case "close"->"End conversation";case "openTrades"->"Open shop";
        case "moveToDialogue"->"Continue automatically";
        case "moveOnScoreboard"->"Check score: "+a[0]+" "+comparison(a[2])+" "+a[1];
        case "moveOnFTBQuest"->"Check quest: "+a[0]+" completed?";
        case "complete"->a.length==0?"Original quest action (no quest assigned)":"Complete quest "+a[0];
        case "setScoreboard"->"Set score: "+a[0]+" = "+a[1];case "addScoreboard"->"Add "+a[1]+" to score "+a[0];
        case "tpLocation"->"Teleport player to "+String.join(" ",a);
        case "setblock"->"Set block "+a[3]+" at "+a[0]+" "+a[1]+" "+a[2];default->FlashNpcEditorData.action(node);
    };}
    public static String title(JsonObject node){if(gate(node))return action(node);String text=node.get("text").getAsString().strip().replace('\n',' ');return text.isEmpty()?action(node):(node.get("top").getAsBoolean()?"NPC: ":"You: ")+text;}
    public static List<Edge> edges(JsonObject graph,String key){var n=graph.getAsJsonObject("nodes").getAsJsonObject(key);var a=FlashNpcEditorData.arguments(n);var out=new ArrayList<Edge>();switch(FlashNpcEditorData.action(n)){
        case "moveToDialogue"->out.add(new Edge(FlashNpcEditorData.target(graph,a[0]),"Continue",true));
        case "moveOnFTBQuest"->{out.add(new Edge(FlashNpcEditorData.target(graph,a[1]),"Quest complete",true));out.add(new Edge(FlashNpcEditorData.target(graph,a[2]),"Quest incomplete",true));}
        case "moveOnScoreboard"->{out.add(new Edge(FlashNpcEditorData.target(graph,a[3]),"If "+a[0]+" "+comparison(a[2])+" "+a[1],true));String inverse=switch(a[2]){case "min"->"<";case "max"->">";default->"!=";};out.add(new Edge(FlashNpcEditorData.target(graph,a[4]),"If "+a[0]+" "+inverse+" "+a[1],true));}
    }
        for(var child:n.getAsJsonArray("children"))out.add(new Edge(child.getAsString(),automatic(n)?"Reply if check cannot run":"Player reply",false));return List.copyOf(out);
    }
    public static List<Row> rows(JsonObject graph){var out=new ArrayList<Row>();var seen=new HashSet<String>();walk(graph,graph.get("init").getAsString(),0,"Conversation starts",seen,out);for(String key:graph.getAsJsonObject("nodes").keySet())if(!seen.contains(key))walk(graph,key,0,"Not reached from start",seen,out);return List.copyOf(out);}
    /** Spoken routes in progression order; silent checks remain editable in the all-nodes view. */
    public static List<Row> conversationRows(JsonObject graph){var out=new ArrayList<Row>();conversation(graph,graph.get("init").getAsString(),0,"Conversation starts",new HashSet<>(),out);return out.isEmpty()?rows(graph):List.copyOf(out);}
    private static void conversation(JsonObject graph,String key,int depth,String via,Set<String> seen,List<Row> out){
        if(key==null||!graph.getAsJsonObject("nodes").has(key))return;var node=graph.getAsJsonObject("nodes").getAsJsonObject(key);boolean reference=!seen.add(key),silent=gate(node);
        if(!silent)out.add(new Row(key,depth,via,reference));if(reference)return;
        var routes=new ArrayList<>(edges(graph,key));boolean incompleteFirst=FlashNpcEditorData.action(node).equals("moveOnFTBQuest");
        if(FlashNpcEditorData.action(node).equals("moveOnScoreboard")){var a=FlashNpcEditorData.arguments(node);try{int score=Integer.parseInt(a[1]);boolean zeroPasses=switch(a[2]){case "min"->0>=score;case "max"->0<=score;default->score==0;};incompleteFirst=!zeroPasses;}catch(NumberFormatException draft){incompleteFirst=true;}}
        if(incompleteFirst)Collections.swap(routes,0,1);
        for(var edge:routes)conversation(graph,edge.target(),depth+(silent||edge.automatic()?0:1),silent?via+" · "+edge.label():edge.label(),seen,out);
    }
    private static void walk(JsonObject graph,String key,int depth,String via,Set<String> seen,List<Row> out){if(key==null||!graph.getAsJsonObject("nodes").has(key))return;boolean reference=!seen.add(key);out.add(new Row(key,depth,via,reference));if(reference)return;for(var edge:edges(graph,key))walk(graph,edge.target(),depth+1,edge.label(),seen,out);}
    public static List<Edge> incoming(JsonObject graph,String key){var out=new ArrayList<Edge>();for(String parent:graph.getAsJsonObject("nodes").keySet())for(var edge:edges(graph,parent))if(key.equals(edge.target()))out.add(new Edge(parent,edge.label(),edge.automatic()));return List.copyOf(out);}
}
