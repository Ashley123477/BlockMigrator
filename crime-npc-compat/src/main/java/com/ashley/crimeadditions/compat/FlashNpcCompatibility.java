package com.ashley.crimeadditions.compat;

import com.google.gson.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/** Permanent opt-in compatibility for entities explicitly marked by the offline converter.
 * The outer subscriber has no CustomNPCs linkage and is safe without that optional mod. */
@EventBusSubscriber(modid="crimeadditions")
public final class FlashNpcCompatibility {
    public static final String MARKER="crimeadditions:flashnpc";
    @SubscribeEvent public static void before(net.neoforged.neoforge.event.server.ServerAboutToStartEvent event) {
        var pending=event.getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve(".flashnpc-migration-pending");
        if(java.nio.file.Files.exists(pending))throw new IllegalStateException("Interrupted Flash NPC migration: resume or rollback its transaction before starting this world. "+pending);
    }
    @SubscribeEvent public static void started(ServerStartedEvent event) {
        if(ModList.get().isLoaded("customnpcs"))Native.install();
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event) {
        if(ModList.get().isLoaded("customnpcs")){Native.clear();FlashNpcEditor.clear();}
    }
    @SubscribeEvent public static void joined(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event) {
        if(!event.getLevel().isClientSide&&event.getEntity().getPersistentData().contains(MARKER)&&ModList.get().isLoaded("customnpcs")){Native.recoverHankSkin(event.getEntity());Native.preserveAI(event.getEntity());}
    }
    @SubscribeEvent public static void tick(EntityTickEvent.Post event) {
        var entity=event.getEntity();
        if(entity.level().isClientSide||!entity.getPersistentData().contains(MARKER))return;
        if(!entity.isAlive())return;
        if(ModList.get().isLoaded("customnpcs"))Native.preserveAI(entity);
        var data=entity.getPersistentData().getCompound(MARKER);
        if(!FlashNpcEditorData.flag(data,"returnOrigin"))return;
        var settings=FlashNpcEditorData.settings(data);
        int ticks=data.getInt("originTicks")+1;
        if(ticks>settings.getInt("returnInterval")) {
            ticks=0;var origin=data.contains("activeOrigin")?data.getCompound("activeOrigin"):data.getCompound("source").getCompound("origin").copy();
            if(data.contains("settings"))for(String a:List.of("X","Y","Z"))origin.putInt(a,settings.getInt("origin"+a));
            BlockPos pos=new BlockPos(origin.getInt("X"),origin.getInt("Y"),origin.getInt("Z"));
            if(pos.equals(BlockPos.ZERO)&&!data.contains("settings")) {pos=entity.blockPosition();origin.putInt("X",pos.getX());origin.putInt("Y",pos.getY());origin.putInt("Z",pos.getZ());}
            data.put("activeOrigin",origin);
            if(!entity.blockPosition().equals(pos))entity.setPos(pos.getX()+0.5,pos.getY()+0.5,pos.getZ()+0.5);
        }
        data.putInt("originTicks",ticks);
    }
    @SubscribeEvent public static void interact(PlayerInteractEvent.EntityInteractSpecific event) {
        if(!ownsInteraction(event.getTarget()))return;
        if(!ModList.get().isLoaded("customnpcs"))return;
        if(Native.editor(event.getEntity()))return;
        if(event.getHand()==InteractionHand.MAIN_HAND&&event.getEntity() instanceof ServerPlayer player)Native.interact(player,event.getTarget());
        event.setCanceled(true);event.setCancellationResult(InteractionResult.SUCCESS);
    }
    @SubscribeEvent public static void interactGeneric(PlayerInteractEvent.EntityInteract event) {
        if(!ownsInteraction(event.getTarget()))return;
        if(!ModList.get().isLoaded("customnpcs"))return;
        if(Native.editor(event.getEntity()))return;
        if(event.getHand()==InteractionHand.MAIN_HAND&&event.getEntity() instanceof ServerPlayer player)Native.interact(player,event.getTarget());
        event.setCanceled(true);event.setCancellationResult(InteractionResult.SUCCESS);
    }
    private static boolean ownsInteraction(net.minecraft.world.entity.Entity entity) {
        if(entity.getPersistentData().contains(MARKER))return !FlashNpcEditorData.mode(entity.getPersistentData().getCompound(MARKER)).equals("native");
        return entity.level().isClientSide&&entity.getPersistentData().contains("crimeadditions:flashnpc_geometry")&&!entity.getPersistentData().getCompound("crimeadditions:flashnpc_geometry").getString("interactionMode").equals("native");
    }
    @SubscribeEvent public static void attack(net.neoforged.neoforge.event.entity.player.AttackEntityEvent event) {
        if(!event.getTarget().getPersistentData().contains(MARKER))return;
        boolean editor=!event.getEntity().level().isClientSide&&event.getEntity() instanceof ServerPlayer player&&ModList.get().isLoaded("customnpcs")&&Native.editor(player);
        if(editor||!FlashNpcEditorData.flag(event.getTarget().getPersistentData().getCompound(MARKER),"playerDamage"))event.setCanceled(true);
        if(editor)event.getTarget().discard();
    }
    @SubscribeEvent public static void playerDamage(LivingIncomingDamageEvent event) {
        // Flash skipAttackInteraction consumes player attacks without applying damage.
        if(event.getEntity().getPersistentData().contains(MARKER)&&!FlashNpcEditorData.flag(event.getEntity().getPersistentData().getCompound(MARKER),"playerDamage")&&event.getSource().is(net.minecraft.world.damagesource.DamageTypes.PLAYER_ATTACK))
            event.setCanceled(true);
    }
    @SubscribeEvent public static void logout(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        if(ModList.get().isLoaded("customnpcs")){Native.logout(event.getEntity().getUUID());FlashNpcEditor.logout(event.getEntity().getUUID());}
    }
    public static final class Native {
        public static final String HANK_SKIN="http://textures.minecraft.net/texture/386b1ab074585b268af1ba67483375b7a6efc68b59f9167f833712c323242556";
        public static void recoverHankSkin(net.minecraft.world.entity.Entity entity) {
            if(!(entity instanceof noppes.npcs.entity.EntityNPCInterface npc)||!entity.getUUID().toString().equals("55309ed8-f269-48ca-87af-96700a5f81f8"))return;
            var marker=entity.getPersistentData().getCompound(MARKER);
            if(!entity.getPersistentData().contains(MARKER)||marker.getBoolean("hankSkinTemplateChecked"))return;
            marker.putBoolean("hankSkinTemplateChecked",true);
            if(npc.display.getSkinUrl().isEmpty()&&marker.getCompound("source").getString("texture").isEmpty()) {
                npc.display.setSkinUrl(HANK_SKIN);
                npc.display.skinType=1;
                marker.putString("hankSkinRecoveryTemplate","flashnpcs/saves/bd05f849-400d-4227-b298-35d059b24dfa/Hank.json");
                marker.putString("hankSkinRecoveredUrl",HANK_SKIN);
            }
        }
        public static void logout(UUID player){sessions.remove(player);tradeSessions.remove(player);}
        public static boolean editor(net.minecraft.world.entity.player.Player player) {
            return player.isCreative()&&player.hasPermissions(4)&&player.getMainHandItem().getItem() instanceof noppes.npcs.items.ItemNpcWand;
        }
        private static java.lang.reflect.Field goalsField,targetsField;
        public static void preserveAI(net.minecraft.world.entity.Entity entity) {
            if(!(entity instanceof noppes.npcs.entity.EntityNPCInterface npc))return;
            var marker=npc.getPersistentData().getCompound(MARKER);
            if(!FlashNpcEditorData.flag(marker,"legacyAI"))return;
            var settings=FlashNpcEditorData.settings(marker);
            try {
                if(goalsField==null) {
                    goalsField=net.minecraft.world.entity.Mob.class.getDeclaredField("goalSelector");goalsField.setAccessible(true);
                    targetsField=net.minecraft.world.entity.Mob.class.getDeclaredField("targetSelector");targetsField.setAccessible(true);
                }
                var goals=(net.minecraft.world.entity.ai.goal.GoalSelector)goalsField.get(npc);
                var targets=(net.minecraft.world.entity.ai.goal.GoalSelector)targetsField.get(npc);
                if(goals.getAvailableGoals().size()!=1||!(goals.getAvailableGoals().iterator().next().getGoal() instanceof net.minecraft.world.entity.ai.goal.LookAtPlayerGoal)) {
                    goals.removeAllGoals(g->true);goals.addGoal(10,new net.minecraft.world.entity.ai.goal.LookAtPlayerGoal(npc,net.minecraft.world.entity.player.Player.class,(float)settings.getDouble("lookRange")));
                }
                targets.removeAllGoals(g->true);
                npc.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED).setBaseValue(settings.getDouble("movementSpeed"));
                npc.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.STEP_HEIGHT).setBaseValue(settings.getDouble("stepHeight"));
                if(npc.currentAnimation!=npc.ais.getAnimation())npc.setCurrentAnimation(npc.ais.getAnimation());
                var source=npc.getPersistentData().getCompound(MARKER).getCompound("source");
                float expectedHeight=geometry(marker).getFloat("height");
                if(!settings.getString("pose").equals("native")&&Math.abs(npc.getBbHeight()-expectedHeight)>0.0001)npc.refreshDimensions();
            }catch(ReflectiveOperationException error){throw new IllegalStateException("Installed engine AI fields changed; Flash compatibility requires update",error);}
        }
        private static boolean installed;
        public record Line(boolean npc,String text) {}
        private record Session(UUID npc,int dialog,String key,long at,List<Line> history) {}
        private static final Map<UUID,Session> sessions=new HashMap<>();
        public static void invalidate(UUID npc){sessions.entrySet().removeIf(e->e.getValue().npc.equals(npc));tradeSessions.entrySet().removeIf(e->e.getValue().npc.equals(npc));}
        public static net.minecraft.nbt.CompoundTag geometry(net.minecraft.nbt.CompoundTag marker){
            var out=new net.minecraft.nbt.CompoundTag();var settings=FlashNpcEditorData.settings(marker);var source=marker.getCompound("source");String pose=settings.getString("pose");
            boolean crouch=pose.equals("crouching")||pose.equals("source")&&source.getBoolean("crouching"),sit=pose.equals("sitting")||pose.equals("source")&&source.getBoolean("sitting");
            out.putBoolean("crouching",crouch);out.putBoolean("sitting",sit);out.putBoolean("nativePose",pose.equals("native"));out.putFloat("height",crouch?1.5f:sit?1.3f:1.8f);out.putString("interactionMode",settings.getString("interactionMode"));return out;
        }
        public static void install() {
            if(!installed) {noppes.npcs.api.wrapper.WrapperNpcAPI.EVENT_BUS.addListener(Native::option);noppes.npcs.api.wrapper.WrapperNpcAPI.EVENT_BUS.addListener(Native::tradeButton);noppes.npcs.api.wrapper.WrapperNpcAPI.EVENT_BUS.addListener(Native::dialogClose);noppes.npcs.api.wrapper.WrapperNpcAPI.EVENT_BUS.addListener(Native::guiClose);installed=true;}
        }
        private static void dialogClose(noppes.npcs.api.event.DialogEvent.CloseEvent event){sessions.remove(event.player.getUUID());}
        private static void guiClose(noppes.npcs.api.event.CustomGuiEvent.CloseEvent event){
            var session=tradeSessions.get(event.player.getUUID());
            if(session!=null&&event.gui.getID()==TRADE_GUI&&event.player.getMCEntity().containerMenu.containerId==session.container)
                tradeSessions.remove(event.player.getUUID());
        }
        public static void clear(){sessions.clear();tradeSessions.clear();}
        public static void interact(ServerPlayer player,net.minecraft.world.entity.Entity entity) {
            if(!(entity instanceof noppes.npcs.entity.EntityNPCInterface npc))return;
            var marker=npc.getPersistentData().getCompound(MARKER);
            if(FlashNpcEditorData.mode(marker).equals("disabled"))return;
            var active=sessions.get(player.getUUID());
            if(active!=null&&active.npc.equals(npc.getUUID())&&noppes.npcs.controllers.data.PlayerData.get(player).dialogId==active.dialog)return;
            var trade=tradeSessions.get(player.getUUID());
            if(trade!=null) {
                if(activeTrade(player,trade)&&npc.getUUID().equals(trade.npc))return;
                if(!activeTrade(player,trade))tradeSessions.remove(player.getUUID());
            }
            String raw=FlashNpcEditorData.graphText(npc.getPersistentData().getCompound(MARKER));
            if(raw.isEmpty()||!FlashNpcEditorData.flag(marker,"dialogueEnabled")) {openTrades(player,npc);return;}
            JsonObject graph=JsonParser.parseString(raw).getAsJsonObject();
            enter(player,npc,graph,graph.get("init").getAsString(),true,new ArrayList<>());
        }
        private static void option(noppes.npcs.api.event.DialogEvent.OptionEvent event) {
            var entity=event.npc.getMCEntity();
            if(!(entity instanceof noppes.npcs.entity.EntityNPCInterface npc)||!npc.getPersistentData().contains(MARKER)||!FlashNpcEditorData.mode(npc.getPersistentData().getCompound(MARKER)).equals("migrated"))return;
            event.setCanceled(true);
            if(!(event.player.getMCEntity() instanceof ServerPlayer player))return;
            choose(player,npc,event.dialog.getId(),event.option.getSlot());
        }
        public static void choose(ServerPlayer player,noppes.npcs.entity.EntityNPCInterface npc,int dialogId,int slot) {
            Session session=sessions.get(player.getUUID());
            if(session==null||!session.npc.equals(npc.getUUID())||session.dialog!=dialogId||noppes.npcs.controllers.data.PlayerData.get(player).dialogId!=dialogId||npc.distanceToSqr(player)>64||player.serverLevel()!=npc.level())return;
            JsonObject graph=JsonParser.parseString(FlashNpcEditorData.graphText(npc.getPersistentData().getCompound(MARKER))).getAsJsonObject();
            JsonObject node=graph.getAsJsonObject("nodes").getAsJsonObject(session.key);
            if(slot<0||slot>=node.getAsJsonArray("children").size())return;
            sessions.remove(player.getUUID()); // prevent replay while action runs
            enter(player,npc,graph,node.getAsJsonArray("children").get(slot).getAsString(),false,new ArrayList<>(session.history));
        }
        public static String evaluate(ServerPlayer player,JsonObject graph,String key,int depth) {
            if(depth>64)throw new IllegalStateException("Flash dialogue transition cycle");
            String next=next(player,graph,key);return next==null?key:evaluate(player,graph,next,depth+1);
        }
        private static String next(ServerPlayer player,JsonObject graph,String key) {
            JsonObject node=graph.getAsJsonObject("nodes").getAsJsonObject(key);String[] split={FlashNpcEditorData.action(node)};String[] a=FlashNpcEditorData.arguments(node);String next=null;
            if(split[0].equals("moveToDialogue"))next=a[0];
            if(split[0].equals("moveOnScoreboard")) {
                var board=player.getScoreboard();var objective=board.getObjective(a[0]);
                var score=objective==null?null:board.getPlayerScoreInfo(player,objective);
                if(objective==null)return null; // Source does not transition when the objective does not exist.
                int value=score==null?0:score.value(),needed=Integer.parseInt(a[1]);
                boolean ok=switch(a[2]){case "min"->value>=needed;case "max"->value<=needed;default->value==needed;};
                next=a[ok?3:4];
            }
            if(split[0].equals("moveOnFTBQuest")) {
                if(!ModList.get().isLoaded("ftbquests"))return null;
                Boolean completed=QuestSupport.complete(player,a[0]);if(completed==null)return null;
                next=a[completed?1:2];
            }
            return next==null?null:FlashNpcEditorData.target(graph,next);
        }
        public static List<Line> history(ServerPlayer player,JsonObject graph,String key,boolean top,List<Line> prior) {
            List<Line> lines=new ArrayList<>(prior);var node=graph.getAsJsonObject("nodes").getAsJsonObject(key);
            if(top)add(lines,true,node.get("text").getAsString());
            else {add(lines,false,node.get("text").getAsString());add(lines,true,node.get("response").getAsString());}
            for(int depth=0;;depth++) {
                if(depth>64)throw new IllegalStateException("Flash dialogue transition cycle");
                String target=next(player,graph,key);if(target==null)return List.copyOf(lines);
                key=target;node=graph.getAsJsonObject("nodes").getAsJsonObject(key);
                String response=node.get("response").getAsString();
                add(lines,response.isEmpty(),node.get("text").getAsString());add(lines,true,response);
            }
        }
        private static void add(List<Line> lines,boolean npc,String text){if(!text.isEmpty())lines.add(new Line(npc,text));}
        private static void enter(ServerPlayer player,noppes.npcs.entity.EntityNPCInterface npc,JsonObject graph,String key,boolean top,List<Line> prior) {
            List<Line> lines=history(player,graph,key,top,prior);
            var recent=new ArrayList<>(lines);int bytes=recent.stream().mapToInt(l->l.text().getBytes(java.nio.charset.StandardCharsets.UTF_8).length).sum();
            while(recent.size()>128||bytes>FlashNpcEditorData.MAX_GRAPH){for(int i=0;i<2&&!recent.isEmpty();i++)bytes-=recent.removeFirst().text().getBytes(java.nio.charset.StandardCharsets.UTF_8).length;}lines=List.copyOf(recent);
            key=evaluate(player,graph,key,0);JsonObject node=graph.getAsJsonObject("nodes").getAsJsonObject(key);
            String[] split={FlashNpcEditorData.action(node)};String[] a=FlashNpcEditorData.arguments(node);
            if(split[0].equals("close")){sessions.remove(player.getUUID());noppes.npcs.NoppesUtilServer.sendGuiClose(player,0,new net.minecraft.nbt.CompoundTag());return;}
            if(split[0].equals("openTrades")){sessions.remove(player.getUUID());openTrades(player,npc);return;}
            command(player,split[0],a);
            int dialog=node.get("dialogId").getAsInt();
            var nativeDialog=noppes.npcs.controllers.DialogController.instance.get(dialog);
            if(nativeDialog==null)throw new IllegalStateException("Missing native migrated dialog "+dialog);
            sessions.put(player.getUUID(),new Session(npc.getUUID(),dialog,key,player.serverLevel().getGameTime(),lines));
            var displayDialog=nativeDialog.copy(player);
            displayDialog.options.clear();
            var presentation=new net.minecraft.nbt.CompoundTag();presentation.putString("name",npc.display.getName());presentation.putString("player",player.getName().getString());
            presentation.putInt("color",npc.getPersistentData().getCompound(MARKER).getInt("textColor"));var entries=new net.minecraft.nbt.ListTag();
            for(var line:lines){var entry=new net.minecraft.nbt.CompoundTag();entry.putBoolean("npc",line.npc());entry.putString("text",line.text());entries.add(entry);}presentation.put("lines",entries);
            displayDialog.title="crimeadditions:flashnpc:v3:"+UUID.randomUUID();
            int slot=0;for(var child:node.getAsJsonArray("children")) {
                var optionNode=graph.getAsJsonObject("nodes").getAsJsonObject(child.getAsString());
                var option=new noppes.npcs.controllers.data.DialogOption();option.slot=slot;option.optionType=1;option.dialogId=optionNode.get("dialogId").getAsInt();option.title=optionNode.get("text").getAsString().replace("@npc",npc.display.getName()).replace("@p",player.getName().getString());displayDialog.options.put(slot++,option);
            }
            displayDialog.showWheel=false;
            noppes.npcs.NoppesUtilServer.openDialog(player,npc,displayDialog);
            var saved=displayDialog.save(player.registryAccess(),new net.minecraft.nbt.CompoundTag());saved.put("CrimeAdditionsPresentation",presentation);FlashNpcNetwork.send(player,npc.getId(),saved);
        }
        public static int command(ServerPlayer player,String function,String[] a) {
            String command=switch(function) {
                case "complete" -> a.length==0?null:"ftbquests change_progress "+player.getGameProfile().getName()+" complete "+a[0];
                case "setScoreboard" -> "scoreboard players set "+player.getGameProfile().getName()+" "+a[0]+" "+a[1];
                case "addScoreboard" -> "scoreboard players add "+player.getGameProfile().getName()+" "+a[0]+" "+a[1];
                case "setblock" -> "setblock "+String.join(" ",a);
                case "tpLocation" -> "tp "+player.getGameProfile().getName()+" "+String.join(" ",a);
                default -> null;
            };
            // Flash uses silent MinecraftServer source, not the player's or NPC's permissions/position.
            if(command==null)return 0;
            var console=player.getServer().createCommandSourceStack().withPermission(4).withSuppressedOutput();
            // This FTB version's editor predicate rejects the console solely because
            // it lacks a player identity. Supply identity without changing server
            // coordinates/dimension, authority, or the actual player's permissions.
            if(function.equals("complete"))console=console.withEntity(player);
            player.getServer().getCommands().performPrefixedCommand(console,command);
            return 1;
        }
        private record TradeSession(UUID npc,int container,int page) {}
        private static final Map<UUID,TradeSession> tradeSessions=new HashMap<>();
        public static final int TRADE_GUI=174281901;
        private static boolean activeTrade(ServerPlayer player,TradeSession session) {
            return player.containerMenu.containerId==session.container&&player.containerMenu instanceof noppes.npcs.containers.ContainerCustomGui menu
                &&menu.customGui!=null&&menu.customGui.getID()==TRADE_GUI;
        }
        public static void openTrades(ServerPlayer player,noppes.npcs.entity.EntityNPCInterface npc) {
            openTradesPage(player,npc,0);
        }
        public static void openTradesPage(ServerPlayer player,noppes.npcs.entity.EntityNPCInterface npc,int requestedPage) {
            var marker=npc.getPersistentData().getCompound(MARKER);
            if(!FlashNpcEditorData.flag(marker,"tradesEnabled")||FlashNpcEditorData.mode(marker).equals("disabled"))return;
            var api=noppes.npcs.api.NpcAPI.Instance();
            var wrapped=(noppes.npcs.api.entity.IPlayer<?>)api.getIEntity(player);
            var gui=api.createCustomGui(TRADE_GUI,320,300,false,wrapped);
            gui.addLabel(1,npc.display.getName(),8,4,300,20);
            var recipes=npc.getPersistentData().getCompound(MARKER).getList("trades",10);
            List<Integer> visible=new ArrayList<>();
            for(int i=0;i<recipes.size();i++){var r=recipes.getCompound(i);if((r.contains("buyA")||r.contains("buyB")||r.contains("buyC"))&&(r.contains("sellA")||r.contains("sellB")||r.contains("sellC")))visible.add(i);}
            if(visible.isEmpty())return;
            int pages=(visible.size()+9)/10,page=Math.max(0,Math.min(requestedPage,pages-1));
            int row=0;
            for(int entry=page*10;entry<Math.min(visible.size(),page*10+10);entry++) {
                int i=visible.get(entry);
                var recipe=recipes.getCompound(i);
                boolean input=recipe.contains("buyA")||recipe.contains("buyB")||recipe.contains("buyC");
                boolean output=recipe.contains("sellA")||recipe.contains("sellB")||recipe.contains("sellC");
                if(!input||!output)continue;
                int y=24+row++*23;
                int k=0;
                for(String field:List.of("buyA","buyB","buyC","sellA","sellB","sellC")) {
                    if(recipe.contains(field)) {
                        var stack=net.minecraft.world.item.ItemStack.parse(player.registryAccess(),recipe.getCompound(field)).orElseThrow();
                        gui.addItemRenderer(100+(row-1)*6+k,k<3?8+k*26:132+(k-3)*26,y,20,20,api.getIItemStack(stack));
                    }
                    k++;
                }
                gui.addLabel(400+row,"→",96,y,24,20);gui.addButton(i+1000,"Trade",224,y,72,20);
            }
            // Decorative NPCs and approved omitted trades have no shop to open.
            // Still consume their interaction so the native placeholder trader
            // cannot open through the generic/off-hand fallback path.
            if(row==0)return;
            if(pages>1){gui.addLabel(2,"Page "+(page+1)+" / "+pages,120,274,96,20);if(page>0)gui.addButton(900,"Previous",8,270,88,20);if(page+1<pages)gui.addButton(901,"Next",224,270,88,20);}
            // Opening a menu closes the previous menu synchronously. Record the new
            // session afterwards, and bind it to the actual container, not just a GUI ID.
            wrapped.showCustomGui(gui);
            tradeSessions.put(player.getUUID(),new TradeSession(npc.getUUID(),player.containerMenu.containerId,page));
        }
        private static void tradeButton(noppes.npcs.api.event.CustomGuiEvent.ButtonEvent event) {
            if(event.gui.getID()!=TRADE_GUI)return;
            ServerPlayer player=event.player.getMCEntity();var session=tradeSessions.get(player.getUUID());
            if(session==null||!activeTrade(player,session))return;
            var entity=player.serverLevel().getEntity(session.npc);
            if(!(entity instanceof noppes.npcs.entity.EntityNPCInterface npc)||npc.distanceToSqr(player)>64)return;
            if(event.buttonId==900||event.buttonId==901){openTradesPage(player,npc,session.page+(event.buttonId==900?-1:1));return;}
            var recipes=npc.getPersistentData().getCompound(MARKER).getList("trades",10);int index=event.buttonId-1000;
            if(index<0||index>=recipes.size())return;
            if(!trade(player,recipes.getCompound(index)))player.displayClientMessage(net.minecraft.network.chat.Component.literal("You do not have the required items."),true);
        }
        public static boolean trade(ServerPlayer player,net.minecraft.nbt.CompoundTag recipe) {
            List<net.minecraft.world.item.ItemStack> inputs=new ArrayList<>(),outputs=new ArrayList<>();
            for(String key:List.of("buyA","buyB","buyC"))if(recipe.contains(key))inputs.add(net.minecraft.world.item.ItemStack.parse(player.registryAccess(),recipe.getCompound(key)).orElseThrow());
            for(String key:List.of("sellA","sellB","sellC"))if(recipe.contains(key))outputs.add(net.minecraft.world.item.ItemStack.parse(player.registryAccess(),recipe.getCompound(key)).orElseThrow());
            if(inputs.isEmpty()||outputs.isEmpty())return false;
            var inventory=player.getInventory().items;int[] remaining=new int[inventory.size()];
            for(int i=0;i<remaining.length;i++)remaining[i]=inventory.get(i).getCount();
            for(var required:inputs) {
                int needed=required.getCount();
                for(int i=0;i<remaining.length&&needed>0;i++)if(net.minecraft.world.item.ItemStack.isSameItemSameComponents(required,inventory.get(i))) {
                    int take=Math.min(remaining[i],needed);remaining[i]-=take;needed-=take;
                }
                if(needed>0)return false;
            }
            // Reserve all three costs first; overlapping cost stacks cannot underpay.
            for(int i=0;i<remaining.length;i++)inventory.get(i).setCount(remaining[i]);
            for(var output:outputs) {
                var dropped=player.drop(output.copy(),true,true);
                if(dropped!=null){dropped.setNoPickUpDelay();dropped.setTarget(player.getUUID());}
            }
            player.getInventory().setChanged();player.containerMenu.broadcastChanges();return true;
        }
    }
    private static final class QuestSupport {
        static Boolean complete(ServerPlayer player,String id) {
            var file=dev.ftb.mods.ftbquests.quest.ServerQuestFile.INSTANCE;
            if(file==null)return null;
            dev.ftb.mods.ftbquests.quest.QuestObject quest=null;
            if(id.startsWith("#")) {for(var child:file.getChildren())if(child instanceof dev.ftb.mods.ftbquests.quest.QuestObject object&&child.hasTag(id.substring(1))){quest=object;break;}}
            else quest=file.get(file.getID(id));
            if(quest==null)return null;
            var found=quest;
            return file.getTeamData(player).map(data->data.isCompleted(found)).orElse(false);
        }
    }
}
