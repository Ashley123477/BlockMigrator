package com.ashley.crimeadditions.compat;

import com.google.gson.*;
import com.mojang.brigadier.StringReader;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.commands.arguments.item.ItemParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/** Forms for the whole preserved graph and all six trade slots. No JSON editing is required. */
public final class FlashNpcEditorScreen extends FlashNpcEditorCanvas {
    public final UUID npcId;public final int entityId;private final String npcName;private final Screen parent;
    private UUID token;private long revision;private CompoundTag data,baseline;private JsonObject graph;
    private int page,nodePage,tradePage,tradeIndex;private String nodeKey,search="",slot="buyA",status="";private boolean saving;
    private static final List<String> SLOTS=List.of("buyA","buyB","buyC","sellA","sellB","sellC");
    private static final List<String> SLOT_NAMES=List.of("Cost 1","Cost 2","Cost 3","Output 1","Output 2","Output 3");
    private EditBox itemId,itemCount;private final List<ItemHover> hovers=new ArrayList<>();
    private final Map<String,String> invalidNumbers=new HashMap<>();private String colourDraft;
    private final Deque<String> dialogueBack=new ArrayDeque<>();private boolean allNodes,editGateText;
    private record ItemHover(int x,int y,ItemStack stack){}
    public FlashNpcEditorScreen(Screen parent,int entityId,UUID npcId,String name,UUID token,long revision,CompoundTag data){
        super("Migrated NPC");this.parent=parent;this.entityId=entityId;this.npcId=npcId;this.npcName=name;this.token=token;this.revision=revision;load(data);
    }
    private void load(CompoundTag value){data=value.copy();baseline=value.copy();invalidNumbers.clear();colourDraft=String.format("%06X",data.getInt("textColor"));graph=value.getString("graph").isEmpty()?null:JsonParser.parseString(value.getString("graph")).getAsJsonObject();if(graph!=null&&(nodeKey==null||!graph.getAsJsonObject("nodes").has(nodeKey)))nodeKey=allNodes?graph.get("init").getAsString():firstConversationKey();tradeIndex=Math.max(0,Math.min(tradeIndex,trades().size()-1));}
    private JsonObject nodes(){return graph.getAsJsonObject("nodes");}private JsonObject node(){return nodes().getAsJsonObject(nodeKey);}private ListTag trades(){return data.getList("trades",Tag.TAG_COMPOUND);}private CompoundTag settings(){return data.getCompound("settings");}
    private void changed(){if(graph!=null)data.putString("graph",graph.toString());else data.putString("graph","");status="Unsaved changes";}
    private boolean dirty(){return !data.equals(baseline)||!invalidNumbers.isEmpty()||!colourDraft.matches("[0-9a-fA-F]{6}");}
    private void rebuild(){clearWidgets();labels.clear();hovers.clear();init();}
    @Override protected void init(){
        labels.clear();hovers.clear();
        label(12,12,"Migrated NPC: "+npcName,0xffffff);
        String[] tabs={"Dialogue","Trades","Behaviour","More settings"};for(int i=0;i<tabs.length;i++){int p=i;var b=button(12+i*154,32,148,tabs[i],()->{page=p;rebuild();});b.active=i!=page;}
        if(page==0)dialogue();if(page==1)trader();if(page==2)behaviour();if(page==3)more();
        button(12,448,108,"Back to wand",this::onClose);button(126,448,94,"Reload",()->{if(!dirty())reload();else minecraft.setScreen(new Confirm(this,"Discard draft and reload?",()->{minecraft.setScreen(this);reload();}));});
        var save=button(470,448,158,saving?"Saving…":"Save changes",this::save);save.active=!saving;
        label(230,454,"Revision "+revision,0x9caec0);
        if(saving)for(var child:children())if(child instanceof AbstractWidget widget)widget.active=false;
    }
    private static String plainLine(net.minecraft.util.FormattedCharSequence line){var text=new StringBuilder();line.accept((index,style,codepoint)->{text.appendCodePoint(codepoint);return true;});return text.toString();}
    private void navigate(String key){
        if(key==null||!nodes().has(key)){status="Choose a valid destination in Edit action";return;}
        if(!key.equals(nodeKey))dialogueBack.push(nodeKey);nodeKey=key;editGateText=false;
        if(!allNodes&&FlashNpcDialogueView.conversationRows(graph).stream().noneMatch(r->r.key().equals(key)))allNodes=true;
        alignNodePage();rebuild();
    }
    private String firstConversationKey(){return FlashNpcDialogueView.conversationRows(graph).getFirst().key();}
    private void alignNodePage(){var rows=visibleRows();for(int i=0;i<rows.size();i++)if(rows.get(i).key().equals(nodeKey)){nodePage=i/10;break;}}
    private List<FlashNpcDialogueView.Row> visibleRows(){
        var rows=allNodes?nodes().keySet().stream().map(k->new FlashNpcDialogueView.Row(k,0,"All nodes",false)).toList():FlashNpcDialogueView.conversationRows(graph);
        return rows.stream().filter(r->{var n=nodes().getAsJsonObject(r.key());return (n.get("name").getAsString()+" "+n.get("text").getAsString()+" "+n.get("response").getAsString()+" "+FlashNpcDialogueView.action(n)).toLowerCase(Locale.ROOT).contains(search.toLowerCase(Locale.ROOT));}).toList();
    }
    private void flow(int x,int y,int w,String title,String subtitle,Runnable click){
        var b=addRenderableWidget(new FlowButton(x,y,w,27,title,subtitle,click));
        b.setTooltip(Tooltip.create(Component.literal(title+"\n"+subtitle)));
    }
    private final class FlowButton extends Button{
        final String title,subtitle;
        FlowButton(int x,int y,int w,int h,String title,String subtitle,Runnable click){super(x,y,w,h,Component.literal(title),b->click.run(),DEFAULT_NARRATION);this.title=title;this.subtitle=subtitle;}
        @Override protected void renderWidget(GuiGraphics g,int x,int y,float d){var message=getMessage();setMessage(Component.empty());super.renderWidget(g,x,y,d);setMessage(message);g.drawString(font,shorten(title,getWidth()-12),getX()+6,getY()+4,0xffffff,false);g.drawString(font,shorten(subtitle,getWidth()-12),getX()+6,getY()+16,0xb7cbdc,false);}
    }
    private void paragraph(int x,int y,int width,String text,int colour,int lines){int i=0;for(var line:font.split(Component.literal(text),width)){if(i==lines){label(x,y+i*11,"…",colour);break;}labels.add(new Label(x,y+i++*11,plainLine(line),colour));}}
    private void dialogue(){
        if(graph==null){label(24,90,"This NPC has no migrated dialogue.",0xe5e5e5);button(24,118,220,"Create dialogue",()->{graph=new JsonObject();graph.add("nodes",new JsonObject());graph.add("names",new JsonObject());nodeKey=addNode("Opening dialogue",true);graph.addProperty("init",nodeKey);changed();rebuild();});label(24,158,"Missing original dialogue stays archived. Creating a new dialogue is optional.",0x9caec0);return;}
        var filter=edit(12,65,166,search,128,v->{search=v;nodePage=0;});filter.setHint(Component.literal("Search conversation"));button(184,65,56,"Find",this::rebuild);
        var tree=button(12,92,110,"Conversation",()->{allNodes=false;if(FlashNpcDialogueView.gate(node()))nodeKey=firstConversationKey();alignNodePage();rebuild();});tree.active=allNodes;
        var flat=button(130,92,110,"All nodes",()->{allNodes=true;nodePage=0;rebuild();});flat.active=!allNodes;
        var rows=visibleRows();nodePage=Math.min(nodePage,Math.max(0,(rows.size()-1)/10));
        for(int i=nodePage*10;i<Math.min(rows.size(),nodePage*10+10);i++){var r=rows.get(i);var n=nodes().getAsJsonObject(r.key());int indent=Math.min(4,r.depth())*8;
            String response=n.get("response").getAsString();flow(12+indent,118+(i%10)*27,228-indent,(r.key().equals(nodeKey)?"● ":r.reference()?"↪ ":"")+FlashNpcDialogueView.title(n),!allNodes&&!response.isBlank()?"NPC: "+response:r.via()+" · "+n.get("name").getAsString(),()->navigate(r.key()));}
        pager(12,392,228,nodePage,rows.size(),10,v->{nodePage=v;rebuild();});button(12,414,110,"Add node",()->{String k=addNode("New dialogue",false);changed();navigate(k);});button(130,414,110,"Delete",this::deleteNode);
        var back=button(250,65,54,"Back",()->{while(!dialogueBack.isEmpty()){String k=dialogueBack.pop();if(nodes().has(k)){nodeKey=k;editGateText=false;alignNodePage();rebuild();break;}}});back.active=!dialogueBack.isEmpty();
        button(310,65,54,"Start",()->navigate(allNodes?graph.get("init").getAsString():firstConversationKey()));button(370,65,100,"Preview",()->minecraft.setScreen(new PreviewForm(this)));button(476,65,152,"Node settings",()->minecraft.setScreen(new NodeForm(this)));
        boolean gate=FlashNpcDialogueView.gate(node())&&!editGateText;
        label(250,96,nodeKey.equals(graph.get("init").getAsString())?"Conversation start":gate?"Automatic step":"Conversation step",0x9caec0);
        if(gate){
            paragraph(250,120,370,FlashNpcDialogueView.action(node()),0xffffff,3);
            paragraph(250,160,370,"This check runs automatically. No dialogue is shown here. Choose a branch below to follow the conversation.",0xb7cbdc,3);
            button(250,204,184,"Edit condition / action",()->minecraft.setScreen(new ActionForm(this,nodeKey)));button(442,204,186,"Add spoken text",()->{editGateText=true;rebuild();});
            label(250,244,"Where the conversation goes",0xffffff);int y=262;
            var branches=FlashNpcDialogueView.edges(graph,nodeKey);for(var edge:branches){String target=edge.target();String title=target!=null&&nodes().has(target)?FlashNpcDialogueView.title(nodes().getAsJsonObject(target)):"Destination missing — edit action";
                if(branches.size()>5){var b=button(250,y,378,shorten(edge.label()+" → "+title,366),()->navigate(target));b.setHeight(18);b.setTooltip(Tooltip.create(Component.literal(edge.label()+"\n"+title)));y+=20;}else{flow(250,y,378,edge.label(),title,()->navigate(target));y+=32;}}
        }else{
            boolean npcLine=nodeKey.equals(graph.get("init").getAsString())||node().get("response").getAsString().isEmpty()&&FlashNpcDialogueView.incoming(graph,nodeKey).stream().anyMatch(FlashNpcDialogueView.Edge::automatic);
            label(250,111,npcLine?"NPC says":"Player replies",0xffffff);multiline(250,123,378,60,node().get("text").getAsString(),v->{node().addProperty("text",v);changed();});
            label(250,195,npcLine?"Response (when reached as a reply)":"NPC answers (optional)",0xffffff);multiline(250,207,378,60,node().get("response").getAsString(),v->{node().addProperty("response",v);changed();});
            var action=button(250,282,378,shorten(FlashNpcDialogueView.action(node())+" — edit",364),()->minecraft.setScreen(new ActionForm(this,nodeKey)));action.setTooltip(Tooltip.create(Component.literal(FlashNpcDialogueView.action(node()))));
            label(250,313,"Player replies / next steps",0x9caec0);button(450,308,82,"Link reply",()->pickTarget("Link a player reply",ref->{var choices=node().getAsJsonArray("children");if(choices.size()>=6){status="A dialogue can have at most six choices";return;}for(var c:choices)if(c.getAsString().equals(ref))return;choices.add(ref);changed();rebuild();}));
            button(538,308,90,"New reply",()->{if(node().getAsJsonArray("children").size()>=6){status="A dialogue can have at most six choices";return;}String k=addNode("New reply",false);node().getAsJsonArray("children").add(k);changed();navigate(k);});
            var edges=FlashNpcDialogueView.edges(graph,nodeKey);int row=0,height=edges.size()>6?12:16;for(var edge:edges){String target=edge.target();int y=334+row++*height;String text=target!=null&&nodes().has(target)?FlashNpcDialogueView.title(nodes().getAsJsonObject(target)):"Choose destination";
                var b=button(250,y,344,shorten((edge.automatic()?edge.label()+": ":"")+text,330),()->navigate(target));b.setHeight(height);b.setTooltip(Tooltip.create(Component.literal(text)));
                if(!edge.automatic()){int index=node().getAsJsonArray("children").asList().indexOf(new JsonPrimitive(target));var menu=button(600,y,28,"…",()->minecraft.setScreen(new ChoiceForm(this,nodeKey,index)));menu.setHeight(height);}
            }
        }
    }
    private static final class NodeForm extends FlashNpcEditorCanvas{
        final FlashNpcEditorScreen owner;NodeForm(FlashNpcEditorScreen owner){super("Node settings");this.owner=owner;}
        @Override protected void init(){label(24,18,"Node settings",0xffffff);label(24,54,"Internal name (used to identify this step)",0x9caec0);edit(24,70,592,owner.node().get("name").getAsString(),160,v->{owner.node().addProperty("name",v);owner.changed();});button(24,110,284,"Make conversation start",()->{owner.graph.addProperty("init",owner.nodeKey);owner.changed();minecraft.setScreen(owner);});
            label(24,156,"Reached from (click to follow a connection)",0x9caec0);var links=FlashNpcDialogueView.incoming(owner.graph,owner.nodeKey);if(links.isEmpty())label(24,180,"No incoming connections",0xe5e5e5);int i=0;for(var edge:links){if(i==10)break;button(24,180+i++*23,592,owner.shorten(edge.label()+": "+FlashNpcDialogueView.title(owner.nodes().getAsJsonObject(edge.target())),570),()->{owner.navigate(edge.target());minecraft.setScreen(owner);});}button(24,448,140,"Back",this::onClose);}
        @Override public void onClose(){minecraft.setScreen(owner);}
    }
    private static final class ChoiceForm extends FlashNpcEditorCanvas{
        final FlashNpcEditorScreen owner;final String key;final int index;ChoiceForm(FlashNpcEditorScreen owner,String key,int index){super("Reply connection");this.owner=owner;this.key=key;this.index=index;}
        @Override protected void init(){label(24,18,"Reply connection",0xffffff);var children=owner.nodes().getAsJsonObject(key).getAsJsonArray("children");button(24,70,592,"Change destination",()->minecraft.setScreen(new TargetPicker(this,"Change reply destination",ref->{children.set(index,new JsonPrimitive(ref));owner.changed();minecraft.setScreen(owner);},owner)));
            button(24,110,284,"Move up",()->{owner.move(children,index,-1);minecraft.setScreen(owner);});button(332,110,284,"Move down",()->{owner.move(children,index,1);minecraft.setScreen(owner);});button(24,150,592,"Unlink reply (keep its dialogue)",()->{children.remove(index);owner.changed();minecraft.setScreen(owner);});button(24,448,140,"Back",this::onClose);}
        @Override public void onClose(){minecraft.setScreen(owner);}
    }
    private static final class PreviewForm extends FlashNpcEditorCanvas{
        final FlashNpcEditorScreen owner;String key;final List<String> transcript=new ArrayList<>();int transcriptPage;
        PreviewForm(FlashNpcEditorScreen owner){super("Conversation preview");this.owner=owner;enter(owner.graph.get("init").getAsString(),true,false);}
        void enter(String next,boolean first,boolean automatic){if(next==null||!owner.nodes().has(next)){transcript.add("Missing destination. Configure this action before saving.");return;}key=next;var n=owner.nodes().getAsJsonObject(key);String text=n.get("text").getAsString(),response=n.get("response").getAsString();if(!text.isBlank())transcript.add((first||automatic&&response.isEmpty()?"NPC: ":"You: ")+text);if(!first&&!response.isBlank())transcript.add("NPC: "+response);if(!FlashNpcEditorData.action(n).isEmpty())transcript.add("[Would "+FlashNpcDialogueView.action(n).toLowerCase(Locale.ROOT)+"]");transcriptPage=Math.max(0,(lines().size()-1)/23);}
        List<String> lines(){var out=new ArrayList<String>();for(String text:transcript){for(var line:owner.font.split(Component.literal(text),350))out.add(plainLine(line));out.add("");}return out;}
        @Override protected void init(){labels.clear();label(24,18,"Conversation preview: "+owner.npcName,0xffffff);label(24,42,"Preview only. Commands, quests, trades and teleports are never executed.",0x8edea5);var lines=lines();transcriptPage=Math.min(transcriptPage,Math.max(0,(lines.size()-1)/23));int y=74;for(int i=transcriptPage*23;i<Math.min(lines.size(),transcriptPage*23+23);i++)label(24,y+(i%23)*13,lines.get(i),0xffffff);
            var n=owner.nodes().getAsJsonObject(key);label(392,74,FlashNpcDialogueView.automatic(n)?"Choose a test outcome":"Player replies",0x9caec0);int i=0;for(var edge:FlashNpcDialogueView.edges(owner.graph,key)){String target=edge.target();String text=edge.automatic()?edge.label():target!=null&&owner.nodes().has(target)?owner.nodes().getAsJsonObject(target).get("text").getAsString():"Missing destination";var b=button(392,100+i++*34,224,owner.shorten(text,210),()->{if(transcript.size()>100){transcript.add("Preview limit reached. Restart to continue.");return;}enter(target,false,edge.automatic());clearWidgets();init();});b.setTooltip(Tooltip.create(Component.literal(text)));}
            if(i==0)label(392,110,"End of this conversation",0x9caec0);button(24,400,110,"Earlier lines",()->{transcriptPage=Math.max(0,transcriptPage-1);clearWidgets();init();});button(256,400,110,"Later lines",()->{if((transcriptPage+1)*23<lines.size())transcriptPage++;clearWidgets();init();});button(24,448,140,"Back to editor",this::onClose);button(476,448,140,"Restart preview",()->{transcript.clear();enter(owner.graph.get("init").getAsString(),true,false);clearWidgets();init();});}
        @Override public void onClose(){minecraft.setScreen(owner);}
    }
    private String addNode(String text,boolean first){String key="edit_"+UUID.randomUUID().toString().substring(0,8);var n=new JsonObject();n.addProperty("key",key);n.addProperty("name",key);n.addProperty("text",text);n.addProperty("response","");n.addProperty("function",first?"":"close");n.addProperty("top",first);n.add("children",new JsonArray());n.addProperty("dialogId",-1);nodes().add(key,n);graph.getAsJsonObject("names").addProperty(key,key);return key;}
    private void deleteNode(){
        if(nodeKey.equals(graph.get("init").getAsString())){status="Choose another initial node before deleting this one";return;}
        for(var edge:FlashNpcDialogueView.incoming(graph,nodeKey))if(!edge.target().equals(nodeKey)){status="Unlink incoming replies or change their action destinations first";return;}
        var names=graph.getAsJsonObject("names");new ArrayList<>(names.keySet()).stream().filter(k->names.get(k).getAsString().equals(nodeKey)).forEach(names::remove);nodes().remove(nodeKey);nodeKey=graph.get("init").getAsString();changed();rebuild();
    }
    private void move(JsonArray a,int i,int delta){int j=i+delta;if(j<0||j>=a.size())return;var current=a.get(i);a.set(i,a.get(j));a.set(j,current);changed();rebuild();}
    private void pickTarget(String title,Consumer<String> choose){minecraft.setScreen(new TargetPicker(this,title,choose));}
    private void trader(){
        label(12,70,"Trade rows",0x9caec0);tradePage=Math.min(tradePage,Math.max(0,(trades().size()-1)/13));for(int i=tradePage*13;i<Math.min(trades().size(),tradePage*13+13);i++){int index=i;var b=button(12,89+(i%13)*21,144,"Trade "+(i+1),()->{tradeIndex=index;rebuild();});b.active=i!=tradeIndex;}
        button(12,368,70,"Move ↑",()->moveTrade(-1));button(86,368,70,"Move ↓",()->moveTrade(1));
        pager(12,392,144,tradePage,trades().size(),13,v->{tradePage=v;rebuild();});button(12,414,70,"Add row",()->{if(trades().size()>=256){status="At most 256 trade rows";return;}trades().add(new CompoundTag());tradeIndex=trades().size()-1;tradePage=tradeIndex/13;changed();rebuild();});button(86,414,70,"Delete",()->{if(trades().isEmpty())return;trades().remove(tradeIndex);tradeIndex=Math.max(0,Math.min(tradeIndex,trades().size()-1));changed();rebuild();});
        if(trades().isEmpty()){label(180,92,"No trades. Add a row to configure costs and outputs.",0xe5e5e5);return;}
        label(185,74,"Costs",0x9caec0);label(429,74,"Outputs",0x9caec0);for(int i=0;i<6;i++){String field=SLOTS.get(i);int x=i<3?185+i*54:429+(i-3)*54;button(x,94,46,slot.equals(field)?"●":"",()->{slot=field;rebuild();});}
        label(376,100,"→",0xffffff);label(185,147,"Selected slot: "+SLOT_NAMES.get(SLOTS.indexOf(slot)),0xffffff);
        var stack=slotStack();label(185,171,"Item ID (or /give item syntax)",0x9caec0);label(552,171,"Count",0x9caec0);
        itemId=edit(185,183,358,stack.isEmpty()?"":BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(),4096,v->{});itemCount=edit(552,183,76,stack.isEmpty()?"1":""+stack.getCount(),3,v->{});
        button(185,212,105,"Apply ID/count",this::applyItem);button(296,212,104,"Held item",()->copySlot(minecraft.player.getMainHandItem()));button(406,212,104,"Clear slot",()->{trades().getCompound(tradeIndex).remove(slot);changed();rebuild();});button(516,212,112,"Item data…",()->minecraft.setScreen(new ItemDataForm(this)));
        label(185,252,"Click an inventory item to copy it into this slot.",0x9caec0);
        for(int i=0;i<36;i++){int index=i,x=185+(i%9)*32,y=276+(i/9)*32;button(x,y,28,"",()->copySlot(minecraft.player.getInventory().getItem(index)));}
        label(185,416,"Copies keep custom names, lore and other item components.",0x9caec0);
    }
    private ItemStack slotStack(){return trades().isEmpty()||!trades().getCompound(tradeIndex).contains(slot)?ItemStack.EMPTY:ItemStack.parseOptional(minecraft.level.registryAccess(),trades().getCompound(tradeIndex).getCompound(slot));}
    private void moveTrade(int delta){int target=tradeIndex+delta;if(target<0||target>=trades().size())return;var current=trades().get(tradeIndex);trades().set(tradeIndex,trades().get(target));trades().set(target,current);tradeIndex=target;tradePage=tradeIndex/13;changed();rebuild();}
    private void copySlot(ItemStack stack){if(stack.isEmpty()){status="Choose a non-empty item, or use Clear slot";return;}trades().getCompound(tradeIndex).put(slot,stack.copy().save(minecraft.level.registryAccess()));changed();rebuild();}
    private void applyItem(){try{int count=Integer.parseInt(itemCount.getValue());FlashNpcEditorData.require(count>=1&&count<=99,"Count must be 1–99");var current=slotStack();ItemStack stack;
        if(!current.isEmpty()&&BuiltInRegistries.ITEM.getKey(current.getItem()).toString().equals(itemId.getValue()))stack=current.copy();else{var reader=new StringReader(itemId.getValue());var parsed=new ItemParser(minecraft.level.registryAccess()).parse(reader);FlashNpcEditorData.require(!reader.canRead(),"Unexpected text after item");stack=new ItemStack(parsed.item(),count,parsed.components());}stack.setCount(count);copySlot(stack);
        }catch(Exception error){status="Item: "+error.getMessage();}}
    private void behaviour(){
        label(24,76,"Choose how this NPC interacts and moves.",0x9caec0);cycle(24,100,284,"Interaction",settings().getString("interactionMode"),FlashNpcEditorData.MODES,v->settings().putString("interactionMode",v));
        cycle(330,100,284,"Pose",settings().getString("pose"),FlashNpcEditorData.POSES,v->settings().putString("pose",v));
        toggle(24,144,"dialogueEnabled","Dialogue enabled");toggle(330,144,"tradesEnabled","Trades enabled");toggle(24,184,"legacyAI","Preserve migrated AI");toggle(330,184,"returnOrigin","Return to origin");
        label(24,227,"Turn migrated AI off to use the standard wand AI controls.",0x9caec0);label(24,244,"Choose native pose to use the standard wand animation and size.",0x9caec0);
        number(24,280,132,"Movement speed","movementSpeed",false);number(180,280,132,"Step height","stepHeight",false);number(336,280,132,"Look range","lookRange",false);number(492,280,122,"Return ticks","returnInterval",true);
        label(24,337,"Return destination (block coordinates)",0x9caec0);number(24,362,180,"X","originX",true);number(228,362,180,"Y","originY",true);number(432,362,182,"Z","originZ",true);
        button(24,410,260,"Use NPC's current block position",()->{var e=minecraft.level.getEntity(entityId);if(e!=null){settings().putInt("originX",e.blockPosition().getX());settings().putInt("originY",e.blockPosition().getY());settings().putInt("originZ",e.blockPosition().getZ());changed();rebuild();}});
    }
    private void more(){
        label(24,78,"Damage, sounds and equipment drops",0x9caec0);toggle(24,104,"playerDamage","Allow player damage");toggle(330,104,"legacyDamage","Preserve migrated damage rules");toggle(24,144,"legacySounds","Preserve player sounds");toggle(330,144,"legacyDrops","Preserve equipment drop rules");
        label(24,207,"Dialogue text colour (six RGB hex digits)",0x9caec0);edit(24,225,180,colourDraft,6,v->{colourDraft=v;try{if(!v.matches("[0-9a-fA-F]{6}"))throw new IllegalArgumentException();data.putInt("textColor",Integer.parseInt(v,16));changed();}catch(Exception ignored){status="Enter six RGB hex digits";}});
        label(24,282,"Use the standard wand pages for appearance, skin and equipment.",0xe5e5e5);label(24,305,"Disable migrated damage rules to use native damage handling.",0x9caec0);label(24,328,"Native interaction mode uses the wand's native dialogue and role settings.",0x9caec0);label(24,351,"Migrated dialogue and trades remain saved when disabled.",0x9caec0);label(24,397,"Every successful save keeps a server recovery copy of the previous NPC.",0x9caec0);
    }
    private void toggle(int x,int y,String key,String title){button(x,y,284,title+": "+(settings().getBoolean(key)?"ON":"OFF"),()->{settings().putBoolean(key,!settings().getBoolean(key));changed();rebuild();});}
    private void number(int x,int y,int width,String title,String key,boolean integer){label(x,y,title,0x9caec0);edit(x,y+14,width,invalidNumbers.getOrDefault(key,integer?""+settings().getInt(key):""+settings().getDouble(key)),24,v->{try{if(integer)settings().putInt(key,Integer.parseInt(v));else settings().putDouble(key,Double.parseDouble(v));invalidNumbers.remove(key);changed();}catch(Exception ignored){invalidNumbers.put(key,v);status="Invalid number: "+title;}});}
    private void cycle(int x,int y,int width,String title,String value,List<String> options,Consumer<String> set){button(x,y,width,title+": "+value,()->minecraft.setScreen(new Picker(this,title,options,v->{set.accept(v);changed();rebuild();})) );}
    private void pager(int x,int y,int width,int p,int count,int size,Consumer<Integer> go){var prev=button(x,y,36,"<",()->go.accept(p-1));prev.active=p>0;label(x+42,y+6,(p+1)+" / "+Math.max(1,(count+size-1)/size),0x9caec0);var next=button(x+width-36,y,36,">",()->go.accept(p+1));next.active=(p+1)*size<count;}
    private void save(){if(saving)return;try{FlashNpcEditorData.require(invalidNumbers.isEmpty(),"Correct invalid numbers before saving");FlashNpcEditorData.require(colourDraft.matches("[0-9a-fA-F]{6}"),"Enter six RGB hex digits");changed();var checked=FlashNpcEditorData.validate(data);byte[] bytes=FlashNpcEditorData.encode(checked);saving=true;status="Saving on server…";PacketDistributor.sendToServer(new FlashNpcNetwork.EditorSave(npcId,token,revision,bytes));rebuild();}catch(Exception error){saving=false;status=error.getMessage();rebuild();}}
    private void reload(){if(saving)return;PacketDistributor.sendToServer(new FlashNpcNetwork.EditorRequest(entityId,npcId));status="Reloading from server…";}
    public void receive(FlashNpcNetwork.EditorState state){saving=false;if(!state.error().isEmpty()){status=state.error();rebuild();return;}try{token=state.token();revision=state.revision();load(FlashNpcEditorData.decode(state.data()));status="Saved / loaded from server";rebuild();}catch(Exception error){status=error.getMessage();}}
    @Override public void onClose(){if(saving){status="Wait for the server save response";return;}if(dirty()){minecraft.setScreen(new Confirm(this,"Discard unsaved changes?",()->minecraft.setScreen(parent)));return;}minecraft.setScreen(parent);}
    @Override protected void background(GuiGraphics g){super.background(g);if(page<=1)g.fill(page==0?244:164,60,636,432,0xff202c39);}
    @Override protected void draw(GuiGraphics g,int mx,int my,float delta){
        super.draw(g,mx,my,delta);hovers.clear();
        if(page==1&&!trades().isEmpty()){
            var recipe=trades().getCompound(tradeIndex);for(int i=0;i<6;i++){int x=i<3?185+i*54:429+(i-3)*54;String key=SLOTS.get(i);if(recipe.contains(key))renderItem(g,x+15,96,ItemStack.parseOptional(minecraft.level.registryAccess(),recipe.getCompound(key)));}
            for(int i=0;i<36;i++)renderItem(g,191+(i%9)*32,282+(i/9)*32,minecraft.player.getInventory().getItem(i));
        }
        String text=status.isEmpty()?(data.equals(baseline)?"Changes are applied when you save.":"Unsaved changes"):status;g.drawString(font,shorten(text,616),12,436,data.equals(baseline)&&!saving?0x8edea5:0xffd280,false);
        for(var h:hovers)if(mx>=h.x&&my>=h.y&&mx<h.x+18&&my<h.y+18){g.pose().pushPose();g.pose().translate(0,0,1000);g.renderTooltip(font,h.stack,mx,my);g.pose().popPose();break;}
    }
    private void renderItem(GuiGraphics g,int x,int y,ItemStack stack){if(stack.isEmpty())return;g.renderItem(stack,x,y);g.renderItemDecorations(font,stack,x,y);hovers.add(new ItemHover(x,y,stack));}
    private String shorten(String text,int width){return font.plainSubstrByWidth(text.replace('\n',' '),width);}
    private static String actionName(String type){return switch(type){case ""->"No action";case "close"->"Close dialogue";case "openTrades"->"Open trades";case "moveToDialogue"->"Go to dialogue";case "moveOnFTBQuest"->"Branch on FTB quest";case "moveOnScoreboard"->"Branch on scoreboard";case "complete"->"Complete FTB quest";case "setScoreboard"->"Set scoreboard";case "addScoreboard"->"Add to scoreboard";case "setblock"->"Set block";case "tpLocation"->"Teleport player";default->type;};}
    private static List<String> parameters(String type){return switch(type){case "moveToDialogue"->List.of("Target dialogue");case "moveOnFTBQuest"->List.of("Quest ID or #tag","Completed target","Incomplete target");case "moveOnScoreboard"->List.of("Objective","Score","Comparison: min / max / exact","Pass target","Fail target");case "complete"->List.of("Quest ID (blank keeps original no-op)");case "setScoreboard","addScoreboard"->List.of("Objective","Score");case "setblock"->List.of("X","Y","Z","Block ID[state]","Mode: replace / destroy / keep");case "tpLocation"->List.of("X","Y","Z");default->List.of();};}
    private static boolean isTarget(String type,int i){return type.equals("moveToDialogue")||type.equals("moveOnFTBQuest")&&i>0||type.equals("moveOnScoreboard")&&i>2;}
    private static final class ActionForm extends FlashNpcEditorCanvas{
        final FlashNpcEditorScreen owner;final String key;String type;List<String> args;String error="";
        ActionForm(FlashNpcEditorScreen owner,String key){super("Dialogue action");this.owner=owner;this.key=key;var n=owner.nodes().getAsJsonObject(key);type=FlashNpcEditorData.action(n);args=new ArrayList<>(List.of(FlashNpcEditorData.arguments(n)));defaults();}
        void defaults(){int count=parameters(type).size();while(args.size()<count)args.add("");while(args.size()>count)args.removeLast();if(type.equals("setblock")&&args.get(4).isEmpty())args.set(4,"replace");}
        @Override protected void init(){labels.clear();label(24,18,"Action for "+owner.nodes().getAsJsonObject(key).get("name").getAsString(),0xffffff);button(24,48,592,actionName(type)+" — choose action",()->minecraft.setScreen(new Picker(this,"Action",FlashNpcEditorData.ACTIONS,v->{type=v;args.clear();defaults();clearWidgets();init();},FlashNpcEditorScreen::actionName)));
            var labels=parameters(type);for(int i=0;i<labels.size();i++){int index=i,y=91+i*57;label(24,y,labels.get(i),0x9caec0);if(isTarget(type,i)){String target=FlashNpcEditorData.target(owner.graph,args.get(i));String title=target!=null&&owner.nodes().has(target)?owner.nodes().getAsJsonObject(target).get("name").getAsString():"Choose target";button(24,y+14,592,title,()->minecraft.setScreen(new TargetPicker(this,"Branch target",ref->{args.set(index,"@key:"+ref);clearWidgets();init();},owner)));}else if(type.equals("moveOnScoreboard")&&i==2||type.equals("setblock")&&i==4){List<String> values=i==2?List.of("exact","min","max"):List.of("replace","destroy","keep");button(24,y+14,592,args.get(i).isEmpty()?"Choose value":args.get(i),()->minecraft.setScreen(new Picker(this,labels.get(index),values,v->{args.set(index,v);clearWidgets();init();})));}else edit(24,y+14,592,args.get(i),2048,v->args.set(index,v));}
            label(24,400,"Coordinates use the original server-command context. @npc and @p work in text.",0x9caec0);button(24,448,140,"Cancel",this::onClose);button(476,448,140,"Apply action",()->{var n=owner.nodes().getAsJsonObject(key);n.addProperty("function",type);var a=new JsonArray();if(!type.equals("complete")||!args.getFirst().isEmpty())args.forEach(a::add);n.add("arguments",a);owner.changed();minecraft.setScreen(owner);});}
        @Override public void onClose(){minecraft.setScreen(owner);}
    }
    private static final class TargetPicker extends FlashNpcEditorCanvas{
        final Screen back;final Consumer<String> chosen;final FlashNpcEditorScreen owner;String filter="";int page;
        TargetPicker(FlashNpcEditorScreen owner,String title,Consumer<String> chosen){this(owner,title,chosen,owner);}
        TargetPicker(Screen back,String title,Consumer<String> chosen,FlashNpcEditorScreen owner){super(title);this.back=back;this.chosen=chosen;this.owner=owner;}
        @Override protected void init(){labels.clear();label(24,18,getTitle().getString(),0xffffff);edit(24,42,448,filter,128,v->filter=v);button(484,42,132,"Filter",()->{page=0;clearWidgets();init();});var keys=owner.nodes().keySet().stream().filter(k->(owner.nodes().getAsJsonObject(k).get("name").getAsString()+" "+owner.nodes().getAsJsonObject(k).get("text").getAsString()).toLowerCase(Locale.ROOT).contains(filter.toLowerCase(Locale.ROOT))).toList();page=Math.min(page,Math.max(0,(keys.size()-1)/15));for(int i=page*15;i<Math.min(keys.size(),page*15+15);i++){String key=keys.get(i);var n=owner.nodes().getAsJsonObject(key);button(24,76+(i%15)*22,592,owner.shorten(FlashNpcDialogueView.title(n)+" ["+n.get("name").getAsString()+"]",570),()->{chosen.accept(key);minecraft.setScreen(back);});}button(24,414,100,"Previous",()->{if(page>0){page--;clearWidgets();init();}});button(516,414,100,"Next",()->{if((page+1)*15<keys.size()){page++;clearWidgets();init();}});button(24,448,140,"Cancel",this::onClose);}
        @Override public void onClose(){minecraft.setScreen(back);}
    }
    private static final class Picker extends FlashNpcEditorCanvas{
        final Screen back;final List<String> values;final Consumer<String> chosen;final java.util.function.Function<String,String> display;
        Picker(Screen back,String title,List<String> values,Consumer<String> chosen){this(back,title,values,chosen,v->v);}
        Picker(Screen back,String title,List<String> values,Consumer<String> chosen,java.util.function.Function<String,String> display){super(title);this.back=back;this.values=values;this.chosen=chosen;this.display=display;}
        @Override protected void init(){label(24,18,getTitle().getString(),0xffffff);for(int i=0;i<values.size();i++){String value=values.get(i);button(24,60+i*27,592,display.apply(value),()->{chosen.accept(value);minecraft.setScreen(back);});}button(24,448,140,"Cancel",this::onClose);}
        @Override public void onClose(){minecraft.setScreen(back);}
    }
    private static final class Confirm extends FlashNpcEditorCanvas{
        final Screen back;final Runnable yes;Confirm(Screen back,String title,Runnable yes){super(title);this.back=back;this.yes=yes;}
        @Override protected void init(){label(24,180,getTitle().getString(),0xffffff);button(24,220,280,"Keep editing",this::onClose);button(332,220,284,"Discard changes",yes);}
        @Override public void onClose(){minecraft.setScreen(back);}
    }
    private static final class ItemDataForm extends FlashNpcEditorCanvas{
        final FlashNpcEditorScreen owner;String raw,error="";ItemDataForm(FlashNpcEditorScreen owner){super("Item data");this.owner=owner;raw=owner.slotStack().isEmpty()?"{}":owner.slotStack().save(owner.minecraft.level.registryAccess()).toString();}
        @Override protected void init(){label(24,18,"Advanced item data — "+SLOT_NAMES.get(SLOTS.indexOf(owner.slot)),0xffffff);label(24,42,"Optional: full native item SNBT. Inventory copies already preserve these components.",0x9caec0);multiline(24,70,592,328,raw,FlashNpcEditorData.MAX_GRAPH,v->raw=v);button(24,448,140,"Cancel",this::onClose);button(476,448,140,"Apply item data",()->{try{var tag=TagParser.parseTag(raw);var stack=ItemStack.parse(minecraft.level.registryAccess(),tag).orElseThrow(()->new IllegalArgumentException("Invalid item/components"));owner.copySlot(stack);minecraft.setScreen(owner);}catch(Exception e){error=e.getMessage();}});}
        @Override protected void draw(GuiGraphics g,int x,int y,float d){super.draw(g,x,y,d);g.drawString(font,font.plainSubstrByWidth(error,592),24,417,0xffd280,false);}
        @Override public void onClose(){minecraft.setScreen(owner);}
    }
}
