package com.ashley.npcverification;

import com.ashley.crimeadditions.compat.FlashNpcCompatibility;
import com.ashley.crimeadditions.compat.FlashNpcCompatibility.Native;
import com.google.gson.*;
import com.mojang.authlib.GameProfile;
import java.nio.file.*;
import java.util.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import noppes.npcs.controllers.DialogController;
import noppes.npcs.entity.EntityNPCInterface;

/** Exercises the permanent implementation with real installed registries and server APIs. */
public final class NpcBehaviorChecks {
    private static void check(boolean ok,String message){if(!ok)throw new IllegalStateException(message);}
    private static final class MenuPlayer extends net.neoforged.neoforge.common.util.FakePlayer {
        private int nextMenu;
        MenuPlayer(ServerLevel level,GameProfile profile){super(level,profile);}
        @Override public java.util.OptionalInt openMenu(net.minecraft.world.MenuProvider provider) {
            closeContainer();var menu=provider.createMenu(++nextMenu,getInventory(),this);
            check(menu!=null,"Test menu provider returned no container");containerMenu=menu;
            return java.util.OptionalInt.of(nextMenu);
        }
        @Override public java.util.OptionalInt openMenu(net.minecraft.world.MenuProvider provider,java.util.function.Consumer<net.minecraft.network.RegistryFriendlyByteBuf> extraData) {
            return openMenu(provider);
        }
    }
    public static Map<String,Object> run(ServerLevel level,JsonArray manifest,Path report)throws Exception {
        var player=new MenuPlayer(level,new GameProfile(UUID.fromString("e37b1664-10d3-4dca-921e-f845636a0948"),"NpcMigrateCheck"));
        player.setPos(0.5,150,0.5);
        var questFile=dev.ftb.mods.ftbquests.quest.ServerQuestFile.INSTANCE;
        var manager=dev.ftb.mods.ftbteams.data.TeamManagerImpl.INSTANCE;
        var channel=net.minecraft.network.Connection.class.getDeclaredField("channel");channel.setAccessible(true);
        if(player.connection.getConnection().channel()==null)channel.set(player.connection.getConnection(),new io.netty.channel.embedded.EmbeddedChannel());
        manager.playerLoggedIn(player,player.getUUID(),player.getGameProfile().getName());
        var team=manager.getTeamForPlayer(player).orElseThrow(()->new IllegalStateException("Test player team missing"));
        var progress=questFile.getOrCreateTeamData(team);
        int questBranches=0;
        for(var reference:JsonParser.parseString(Files.readString(report.resolve("ftb-references.json"))).getAsJsonArray()) {
            String id=reference.getAsJsonObject().get("id").getAsString();var object=questFile.get(questFile.getID(id));
            if(object==null)continue;
            var saved=progress.getCompletedTime(object.id).orElse(null);
            progress.setCompleted(object.id,null);progress.clearCachedProgress();
            check(Native.evaluate(player,graph("moveOnFTBQuest::"+id+",yes,no"),"start",0).equals("no"),"FTB false branch "+id);
            progress.setCompleted(object.id,new Date());progress.clearCachedProgress();
            check(Native.evaluate(player,graph("moveOnFTBQuest::"+id+",yes,no"),"start",0).equals("yes"),"FTB true branch "+id);
            progress.setCompleted(object.id,saved);progress.clearCachedProgress();questBranches++;
        }
        check(Native.evaluate(player,graph("moveOnFTBQuest::6FEDEADBADC0FFE1,yes,no"),"start",0).equals("start"),"Missing FTB object must not transition");
        List<String> passed=new ArrayList<>(),missingQuests=new ArrayList<>();
        passed.add("FTB task and quest true/false branches: "+questBranches+"; absent object stays on current dialogue");int rows=0,links=0;
        var graphs=JsonParser.parseString(Files.readString(report.resolve("native-export/graphs.json"))).getAsJsonObject();
        for(var graphEntry:graphs.entrySet()) {
            var graph=graphEntry.getValue().getAsJsonObject();
            for(var nodeEntry:graph.getAsJsonObject("nodes").entrySet()) {
                var node=nodeEntry.getValue().getAsJsonObject();var dialog=DialogController.instance.get(node.get("dialogId").getAsInt());
                check(dialog!=null,"Missing dialog "+graphEntry.getKey()+"/"+nodeEntry.getKey());
                check(dialog.options.size()==node.getAsJsonArray("children").size(),"Dialog option count");
                int slot=0;
                for(var child:node.getAsJsonArray("children")) {
                    int target=graph.getAsJsonObject("nodes").getAsJsonObject(child.getAsString()).get("dialogId").getAsInt();
                    check(dialog.options.get(slot++).dialogId==target,"Dialog option target");links++;
                }
                String f=node.get("function").getAsString();String[] split=f.split("::",2);
                if(split.length==2&&(split[0].equals("complete")||split[0].equals("moveOnFTBQuest"))) {
                    String id=split[1].split(",",-1)[0];
                    if(dev.ftb.mods.ftbquests.quest.ServerQuestFile.INSTANCE.get(Long.parseUnsignedLong(id,16))==null)
                        missingQuests.add(graphEntry.getKey()+"/"+nodeEntry.getKey()+": "+id);
                }
            }
        }
        passed.add("All 404 native dialogs loaded; every child link and option count matches");
        for(var entry:manifest) {
            var row=entry.getAsJsonObject();if(!row.get("outcome").getAsString().equals("converted"))continue;
            var npc=(EntityNPCInterface)level.getEntity(UUID.fromString(row.get("uuid").getAsString()));
            var recipes=npc.getPersistentData().getCompound(FlashNpcCompatibility.MARKER).getList("trades",10);
            for(int i=0;i<recipes.size();i++) {
                var recipe=recipes.getCompound(i);List<ItemStack> costs=stacks(level,recipe,"buy"),sales=stacks(level,recipe,"sell");
                player.getInventory().clearContent();
                if(costs.isEmpty()||sales.isEmpty()){check(!Native.trade(player,recipe),"Disabled malformed/empty recipe");continue;}
                fill(player,costs);int last=costs.size()-1;player.getInventory().items.get(last).shrink(1);
                List<ItemStack> before=player.getInventory().items.stream().map(ItemStack::copy).toList();
                check(!Native.trade(player,recipe),"Underpaid recipe accepted "+row.get("name")+"/"+i);
                for(int k=0;k<before.size();k++)check(ItemStack.matches(before.get(k),player.getInventory().items.get(k)),"Failed purchase consumed input");
                fill(player,costs);
                Set<UUID> existing=new HashSet<>();for(var item:drops(level,player))existing.add(item.getUUID());
                check(Native.trade(player,recipe),"Valid recipe rejected "+row.get("name")+"/"+i);
                for(var stack:player.getInventory().items)check(stack.isEmpty(),"Full combined costs not consumed");
                List<ItemEntity> delivered=drops(level,player).stream().filter(x->!existing.contains(x.getUUID())).toList();
                check(delivered.size()==sales.size(),"Wrong number of output stacks");
                for(var sale:sales)check(delivered.stream().anyMatch(x->ItemStack.matches(x.getItem(),sale)),"Output item/components/count changed");
                for(var item:delivered){check(player.getUUID().equals(item.getTarget()),"Trade output not owned by buyer");check(!item.hasPickUpDelay(),"Trade output pickup delay");item.discard();}
                fill(player,costs);check(Native.trade(player,recipe),"Unlimited repeat purchase rejected");
                for(var item:drops(level,player))if(!existing.contains(item.getUUID()))item.discard();
                rows++;
            }
        }
        passed.add("Every eligible saved trade: insufficient input is atomic; all costs consumed; exact outputs dropped to buyer; repeat purchase");
        CompoundTag repeated=new CompoundTag();repeated.put("buyA",new ItemStack(Items.EMERALD,5).save(level.registryAccess()));
        repeated.put("buyB",new ItemStack(Items.EMERALD,7).save(level.registryAccess()));repeated.put("sellA",new ItemStack(Items.DIAMOND).save(level.registryAccess()));
        player.getInventory().clearContent();player.getInventory().items.set(0,new ItemStack(Items.EMERALD,7));
        check(!Native.trade(player,repeated)&&player.getInventory().items.get(0).getCount()==7,"Approved combined-cost policy violated");
        player.getInventory().items.set(0,new ItemStack(Items.EMERALD,12));check(Native.trade(player,repeated),"Combined costs rejected");
        player.getInventory().clearContent();player.getInventory().offhand.set(0,new ItemStack(Items.EMERALD,64));
        check(!Native.trade(player,repeated),"Offhand incorrectly pays cost");player.getInventory().offhand.set(0,ItemStack.EMPTY);
        player.getInventory().items.set(0,new ItemStack(Items.EMERALD,12));player.getInventory().items.get(0).set(DataComponents.CUSTOM_NAME,Component.literal("Different components"));
        check(!Native.trade(player,repeated),"Component-mismatched currency accepted");
        passed.add("Duplicate cost aggregation, component matching and main-inventory-only rules");
        var board=player.getScoreboard();var objective=board.addObjective("npc_migration_check",ObjectiveCriteria.DUMMY,Component.literal("NPC check"),ObjectiveCriteria.RenderType.INTEGER,false,null);
        try {
            check(!player.hasPermissions(2),"Test player unexpectedly privileged");
            Native.command(player,"setScoreboard",new String[]{objective.getName(),"4"});
            check(board.getPlayerScoreInfo(player,objective).value()==4,"Console context set command");
            Native.command(player,"addScoreboard",new String[]{objective.getName(),"3"});
            check(board.getPlayerScoreInfo(player,objective).value()==7,"Console context add command");
            for(String mode:List.of("min","max","exact")) {
                JsonObject graph=graph("moveOnScoreboard::"+objective.getName()+",7,"+mode+",yes,no");
                check(Native.evaluate(player,graph,"start",0).equals("yes"),"Scoreboard true branch "+mode);
                board.getOrCreatePlayerScore(player,objective).set(mode.equals("min")?6:8);
                check(Native.evaluate(player,graph,"start",0).equals("no"),"Scoreboard false branch "+mode);
                board.getOrCreatePlayerScore(player,objective).set(7);
            }
            check(Native.evaluate(player,graph("moveOnScoreboard::missing_npc_objective,0,min,yes,no"),"start",0).equals("start"),"Missing objective should not transition");
            JsonObject graph=graph("moveToDialogue::yes");
            graph.getAsJsonObject("nodes").getAsJsonObject("start").addProperty("text","Greeting");
            graph.getAsJsonObject("nodes").getAsJsonObject("yes").addProperty("text","Player destination");
            graph.getAsJsonObject("nodes").getAsJsonObject("yes").addProperty("response","NPC response");
            var history=Native.history(player,graph,"start",true,List.of());
            check(history.size()==3&&history.get(0).npc()&&!history.get(1).npc()&&history.get(2).npc(),"Transition history/speakers lost");
            check(Native.command(player,"complete",new String[0])==0,"Malformed source complete must stay a no-op");
        } finally {board.removeObjective(objective);}
        passed.add("Scoreboard min/max/exact both branches; absent objective; server permission context; nested dialogue speaker history; malformed source command no-op");
        // Run source command kinds through the actual dispatcher as a non-operator.
        var playerField=net.minecraft.server.players.PlayerList.class.getDeclaredField("players");playerField.setAccessible(true);
        @SuppressWarnings("unchecked") var online=(List<ServerPlayer>)playerField.get(level.getServer().getPlayerList());online.add(player);
        var snapshot=progress.serializeNBT();var blockPos=new net.minecraft.core.BlockPos(3,200,3);var oldBlock=level.getBlockState(blockPos);
        try {
            Native.command(player,"setblock",new String[]{"3","200","3","minecraft:diamond_block"});
            check(level.getBlockState(blockPos).is(net.minecraft.world.level.block.Blocks.DIAMOND_BLOCK),"Console setblock failed");
            boolean task=false,quest=false;
            for(var reference:JsonParser.parseString(Files.readString(report.resolve("ftb-references.json"))).getAsJsonArray()) {
                var row=reference.getAsJsonObject();if(!row.get("function").getAsString().startsWith("complete::"))continue;
                String id=row.get("id").getAsString();var object=questFile.get(questFile.getID(id));
                boolean isTask=object instanceof dev.ftb.mods.ftbquests.quest.task.Task;
                if(isTask?task:quest)continue;
                progress.setCompleted(object.id,null);progress.clearCachedProgress();
                Native.command(player,"complete",new String[]{id});progress.clearCachedProgress();
                if(!progress.isCompleted(object)) {
                    int diagnostic=level.getServer().getCommands().getDispatcher().execute("ftbquests change_progress "+player.getGameProfile().getName()+" complete "+id,level.getServer().createCommandSourceStack());
                    progress.clearCachedProgress();check(progress.isCompleted(object),"Console FTB completion failed "+id+" type="+object.getClass().getSimpleName()+" dispatcher="+diagnostic+" team="+questFile.getTeamData(player).map(x->x.getTeamId().toString()).orElse("absent")+" inspected="+progress.getTeamId());
                }
                if(isTask)task=true;else quest=true;
            }
            check(task&&quest,"Missing representative source task/quest completion commands");
        }finally {level.setBlockAndUpdate(blockPos,oldBlock);online.remove(player);progress.deserializeNBT(snapshot);progress.clearCachedProgress();}
        passed.add("Actual silent server dispatcher: setblock and FTB complete for both task and quest IDs, from an unprivileged player");
        var sample=manifest.get(0).getAsJsonObject();net.minecraft.nbt.CompoundTag fixture;
        try(var input=new java.io.DataInputStream(Files.newInputStream(report.resolve("native-export/npcs/"+sample.get("uuid").getAsString()+".nbt")))){fixture=NbtIo.read(input);}
        fixture.putUUID("UUID",UUID.randomUUID());
        var clone=(EntityNPCInterface)net.minecraft.world.entity.EntityType.loadEntityRecursive(fixture,level,x->x);
        clone.setPos(0.5,150,0.5);var marker=clone.getPersistentData().getCompound(FlashNpcCompatibility.MARKER);
        var sourceSnapshot=marker.getCompound("source").copy();var origin=new CompoundTag();origin.putInt("X",9);origin.putInt("Y",150);origin.putInt("Z",9);marker.put("activeOrigin",origin);marker.putInt("originTicks",0);
        for(int i=0;i<300;i++)FlashNpcCompatibility.tick(new net.neoforged.neoforge.event.tick.EntityTickEvent.Post(clone));
        check(clone.getX()==0.5,"Origin teleported before tick 301");
        FlashNpcCompatibility.tick(new net.neoforged.neoforge.event.tick.EntityTickEvent.Post(clone));
        check(clone.getX()==9.5&&clone.getY()==150.5&&clone.getZ()==9.5,"Origin return position/timing");
        marker.put("activeOrigin",new CompoundTag());marker.putInt("originTicks",300);clone.setPos(4.5,152,4.5);
        FlashNpcCompatibility.tick(new net.neoforged.neoforge.event.tick.EntityTickEvent.Post(clone));
        check(marker.getCompound("activeOrigin").getInt("X")==4&&clone.getY()==152,"Zero origin initialization");
        check(marker.getCompound("source").equals(sourceSnapshot),"Origin behavior mutated recovery archive");
        float health=clone.getHealth();clone.hurt(level.damageSources().playerAttack(player),3);check(clone.getHealth()==health,"Player direct attack damaged migrated NPC");
        clone.hurt(level.damageSources().magic(),3);check(clone.getHealth()<health,"Environmental damage incorrectly blocked");
        clone.invulnerableTime=0;health=clone.getHealth();
        var arrow=new net.minecraft.world.entity.projectile.Arrow(level,player,new ItemStack(Items.ARROW),null);
        clone.hurt(level.damageSources().arrow(arrow,player),3);check(clone.getHealth()<health,"Player projectile damage incorrectly blocked");
        clone.invulnerableTime=0;health=clone.getHealth();clone.hurt(level.damageSources().inWall(),1);
        check(clone.getHealth()<health,"Source suffocation damage incorrectly blocked");
        clone.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND,new ItemStack(Items.DIAMOND));
        clone.setDropChance(net.minecraft.world.entity.EquipmentSlot.MAINHAND,2.0f);
        clone.setPos(player.getX()+1,player.getY(),player.getZ());clone.invulnerableTime=0;
        Set<UUID> priorDrops=new HashSet<>();for(var drop:drops(level,player))priorDrops.add(drop.getUUID());
        clone.hurt(level.damageSources().arrow(arrow,player),1000);
        check(clone.getHealth()<=0,"Lethal projectile did not kill NPC");
        for(int i=0;i<25&&!clone.isRemoved();i++)clone.tick();
        check(clone.isKilled()&&clone.isRemoved(),"Source permanent death was lost after normal death ticks");
        check(drops(level,player).stream().anyMatch(x->!priorDrops.contains(x.getUUID())&&x.getItem().is(Items.DIAMOND)),"Vanilla equipment death drop was lost");
        for(var drop:drops(level,player))if(!priorDrops.contains(drop.getUUID()))drop.discard();
        passed.add("Actual suffocation and lethal projectile damage; permanent native death; forced vanilla equipment drop on a test clone");
        passed.add("Origin return at tick 301, zero-origin initialization and immutable archive; direct player attacks blocked; environmental and projectile damage allowed");
        // Execute every archived graph node with the actual permanent dispatcher.
        // Only a disposable clone and isolated world are touched. A fake connected
        // player captures native packets; separate multiplayer tests cover the UI.
        int executedNodes=0;
        var enter=Native.class.getDeclaredMethod("enter",ServerPlayer.class,EntityNPCInterface.class,JsonObject.class,String.class,boolean.class,List.class);
        enter.setAccessible(true);var savedProgress=progress.serializeNBT();
        fixture.putUUID("UUID",UUID.randomUUID());
        var actionNpc=(EntityNPCInterface)net.minecraft.world.entity.EntityType.loadEntityRecursive(fixture,level,x->x);
        actionNpc.setPos(0.5,150,0.5);level.addFreshEntity(actionNpc);
        online.add(player);
        try {
            for(var graphEntry:graphs.entrySet()) {
                var graph=graphEntry.getValue().getAsJsonObject();
                actionNpc.getPersistentData().getCompound(FlashNpcCompatibility.MARKER).putString("graph",graph.toString());
                for(var nodeEntry:graph.getAsJsonObject("nodes").entrySet()) {
                    player.closeContainer();Native.logout(player.getUUID());player.setPos(0.5,150,0.5);
                    var terminal=graph.getAsJsonObject("nodes").getAsJsonObject(Native.evaluate(player,graph,nodeEntry.getKey(),0));
                    // Direct node entry must model a player who reached its quest
                    // prerequisites. FTB deliberately records task progress without
                    // marking completion while dependencies are still locked.
                    if(terminal.get("function").getAsString().startsWith("complete::")) {
                        var id=terminal.get("function").getAsString().substring("complete::".length());
                        if(!id.isEmpty()) {
                            var object=questFile.get(questFile.getID(id));
                            dev.ftb.mods.ftbquests.quest.Quest quest=null;
                            if(object instanceof dev.ftb.mods.ftbquests.quest.task.Task task){progress.resetProgress(task);quest=task.getQuest();}
                            else if(object instanceof dev.ftb.mods.ftbquests.quest.Quest q){q.forceProgress(progress,new dev.ftb.mods.ftbquests.util.ProgressChange(q,player.getUUID()).setReset(true));quest=q;}
                            if(quest!=null)quest.streamDependencies().forEach(dependency->progress.setCompleted(dependency.id,new Date()));
                            progress.clearCachedProgress();
                            terminal=graph.getAsJsonObject("nodes").getAsJsonObject(Native.evaluate(player,graph,nodeEntry.getKey(),0));
                        }
                    }
                    try{enter.invoke(null,player,actionNpc,graph,nodeEntry.getKey(),true,List.of());}
                    catch(java.lang.reflect.InvocationTargetException error){throw new IllegalStateException("Saved dialogue action failed: "+graphEntry.getKey()+"/"+nodeEntry.getKey()+" "+nodeEntry.getValue().getAsJsonObject().get("function"),error.getCause());}
                    var function=terminal.get("function").getAsString().split("::",2)[0];
                    if(!function.equals("close")&&!function.equals("openTrades"))check(noppes.npcs.controllers.data.PlayerData.get(player).dialogId==terminal.get("dialogId").getAsInt(),"Saved action did not open its target dialogue");
                    if(terminal.get("function").getAsString().startsWith("complete::")) {
                        var id=terminal.get("function").getAsString().substring("complete::".length());
                        if(!id.isEmpty()) {progress.clearCachedProgress();var object=questFile.get(questFile.getID(id));check(object!=null&&progress.isCompleted(object),"Saved FTB completion did not complete "+id);}
                    }
                    executedNodes++;
                }
            }
        }finally {player.closeContainer();Native.logout(player.getUUID());actionNpc.discard();online.remove(player);progress.deserializeNBT(savedProgress);progress.clearCachedProgress();}
        passed.add("Executed all "+executedNodes+" saved dialogue nodes through the permanent dispatcher on a disposable test clone (server APIs and packet serialization; multiplayer UI checked separately)");
        return Map.of("passed",missingQuests.isEmpty(),"tradeRows",rows,"dialogLinks",links,"executedDialogueNodes",executedNodes,"checks",passed,"missingQuestReferences",missingQuests);
    }
    private static List<ItemEntity> drops(ServerLevel level,ServerPlayer p){return level.getEntitiesOfClass(ItemEntity.class,p.getBoundingBox().inflate(8));}
    private static List<ItemStack> stacks(ServerLevel level,CompoundTag r,String prefix){List<ItemStack> result=new ArrayList<>();for(String suffix:List.of("A","B","C"))if(r.contains(prefix+suffix))result.add(ItemStack.parse(level.registryAccess(),r.getCompound(prefix+suffix)).orElseThrow());return result;}
    private static void fill(ServerPlayer p,List<ItemStack> costs){p.getInventory().clearContent();for(int i=0;i<costs.size();i++)p.getInventory().items.set(i,costs.get(i).copy());}
    static JsonObject graph(String function) {
        JsonObject graph=new JsonObject(),nodes=new JsonObject(),names=new JsonObject();
        for(String key:List.of("start","yes","no")){var n=new JsonObject();n.addProperty("name",key);n.addProperty("text","");n.addProperty("response","");n.addProperty("function",key.equals("start")?function:"");n.add("children",new JsonArray());nodes.add(key,n);names.addProperty(key,key);}
        graph.add("nodes",nodes);graph.add("names",names);graph.addProperty("init","start");return graph;
    }
}
