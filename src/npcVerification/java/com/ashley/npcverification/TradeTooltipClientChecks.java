package com.ashley.npcverification;

import com.ashley.crimeadditions.compat.*;
import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.enchantment.Enchantments;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import noppes.npcs.api.wrapper.gui.CustomGuiItemRendererWrapper;
import noppes.npcs.client.gui.custom.GuiCustom;

/** Real login/menu packets, actual cursor hover/render events, and a purchase. Test mod only. */
@EventBusSubscriber(modid="npcverification",value=Dist.CLIENT)
public final class TradeTooltipClientChecks {
    static final Path root=Path.of(System.getProperty("npc.root")),out=root.resolve("outputs/trade-tooltips-20261009");
    static boolean opening,prepared,done,requested,rendered,purchasePassed;static int ticks,index,wait;
    static volatile Throwable serverFailure;static UUID npcId;
    static ItemStack last=ItemStack.EMPTY;static List<String> lines=List.of();static int popups;
    static List<ItemStack> costs,sales;static final List<Map<String,Object>> evidence=new ArrayList<>();
    static void check(boolean ok,String text){if(!ok)throw new IllegalStateException(text);}
    @SubscribeEvent public static void tick(ClientTickEvent.Post event)throws Exception {
        if(!Boolean.getBoolean("npc.tradeTooltipChecks")||done)return;
        var mc=Minecraft.getInstance();
        try {
            if(serverFailure!=null)throw new IllegalStateException("Tooltip server fixture failed",serverFailure);
            if(++ticks>3600)throw new IllegalStateException("Tooltip test timeout at "+index);
            if(mc.screen instanceof AccessibilityOnboardingScreen){mc.options.onboardingAccessibilityFinished();mc.setScreen(new TitleScreen());return;}
            if(!opening&&mc.screen instanceof TitleScreen){opening=true;mc.options.pauseOnLostFocus=false;mc.createWorldOpenFlows().openWorld("npc-fixture",()->{throw new IllegalStateException("Isolated tooltip world did not open");});return;}
            if(mc.level==null||mc.player==null)return;
            if(!prepared){prepared=true;mc.options.advancedItemTooltips=true;mc.getSingleplayerServer().execute(()->prepare(mc));return;}
            if(!(mc.screen instanceof GuiCustom gui)||gui.guiWrapper==null||gui.guiWrapper.getID()!=FlashNpcCompatibility.Native.TRADE_GUI)return;
            if(index>=12) {
                if(!requested) {
                    // Blank spaces, buttons, explicit help, hidden items and modal children must not inherit an item tooltip.
                    check(FlashNpcClient.tradeTooltipStack(gui,gui.getTotalGuiLeft()+31,gui.getTotalGuiTop()+28).isEmpty(),"Gap shows an item tooltip");
                    check(FlashNpcClient.tradeTooltipStack(gui,gui.getTotalGuiLeft()+240,gui.getTotalGuiTop()+32).isEmpty(),"Trade button shows an item tooltip");
                    check(FlashNpcClient.tradeTooltipStack(new TitleScreen(),0,0).isEmpty(),"Unrelated screen handled");
                    var item=item(gui,100);int x=gui.getTotalGuiLeft()+item.getPosX()+4,y=gui.getTotalGuiTop()+item.getPosY()+4;
                    item.setVisible(false);check(FlashNpcClient.tradeTooltipStack(gui,x,y).isEmpty(),"Hidden item shows tooltip");item.setVisible(true);
                    item.setHoverText("Existing help");check(FlashNpcClient.tradeTooltipStack(gui,x,y).isEmpty(),"Explicit help replaced");item.setHoverText(new String[0]);
                    gui.subgui=new GuiCustom(gui.getMenu(),mc.player.getInventory(),Component.empty());check(FlashNpcClient.tradeTooltipStack(gui,x,y).isEmpty(),"Tooltip shows under modal child");gui.subgui=null;
                    requested=true;gui.mouseClicked(gui.getTotalGuiLeft()+240,gui.getTotalGuiTop()+32,0);gui.mouseReleased(gui.getTotalGuiLeft()+240,gui.getTotalGuiTop()+32,0);wait=0;
                } else if(++wait==20)mc.getSingleplayerServer().execute(()->verifyPurchase(mc));
                else if(purchasePassed) {
                    check(!net.neoforged.fml.ModList.get().isLoaded("blockmigrator"),"Client test still loads BlockMigrator");
                    Files.writeString(out.resolve("client-verification.json"),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("passed",true,"hoverCases",evidence,"allThreeInputsAndOutputs",true,"guiScales",List.of(2,3),"customNameAndLore",true,"enchantmentAndAdvancedDetails",true,"singlePopupPerHover",true,"realPurchaseAfterHover",true,"blockMigratorLoaded",false,"scope","Real integrated-server GUI packets and native client rendering; only isolated test world")));
                    done=true;mc.getSingleplayerServer().halt(false);mc.disconnect();mc.stop();
                }
                return;
            }
            if(wait==0) {
                int scale=index<6?2:3;mc.options.guiScale().set(scale);mc.resizeDisplay();
                var item=item(gui,100+index%6);int x=gui.getTotalGuiLeft()+item.getPosX()+8,y=gui.getTotalGuiTop()+item.getPosY()+8;
                check(ItemStack.matches(FlashNpcClient.tradeTooltipStack(gui,x,y),item.getStack().getMCItemStack()),"Hit test does not return full item stack");
                double ratio=mc.getWindow().getGuiScale();org.lwjgl.glfw.GLFW.glfwSetCursorPos(mc.getWindow().getWindow(),x*ratio,y*ratio);rendered=false;
            }
            if(++wait>12&&rendered){index++;wait=0;}
        }catch(Throwable failure){done=true;Files.writeString(out.resolve("client-failure.txt"),failure.toString());throw failure;}
    }
    static CustomGuiItemRendererWrapper item(GuiCustom gui,int id) {return (CustomGuiItemRendererWrapper)gui.guiWrapper.getComponent(id);}
    @SubscribeEvent public static void before(ScreenEvent.Render.Pre event) {
        if(Boolean.getBoolean("npc.tradeTooltipChecks")&&event.getScreen() instanceof GuiCustom){last=ItemStack.EMPTY;lines=List.of();popups=0;}
    }
    @SubscribeEvent public static void gathered(RenderTooltipEvent.GatherComponents event) {
        if(!Boolean.getBoolean("npc.tradeTooltipChecks")||!(Minecraft.getInstance().screen instanceof GuiCustom))return;
        var text=new ArrayList<String>();for(var e:event.getTooltipElements())e.left().ifPresent(t->text.add(t.getString()));lines=text;
    }
    @SubscribeEvent public static void tooltip(RenderTooltipEvent.Pre event) {
        if(!Boolean.getBoolean("npc.tradeTooltipChecks")||!(Minecraft.getInstance().screen instanceof GuiCustom))return;
        last=event.getItemStack().copy();popups++;
    }
    @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.LOWEST) public static void after(ScreenEvent.Render.Post event)throws Exception {
        if(!Boolean.getBoolean("npc.tradeTooltipChecks")||done||rendered||wait<8||index>=12||!(event.getScreen() instanceof GuiCustom gui))return;
        var expected=item(gui,100+index%6).getStack().getMCItemStack();
        if(!ItemStack.matches(expected,last))return;
        check(popups==1,"Duplicate popup over one item: "+popups);check(!lines.isEmpty(),"Tooltip has no text");
        String text=String.join("\n",lines);check(text.contains(expected.getHoverName().getString()),"Item name missing");
        check(text.contains(BuiltInRegistries.ITEM.getKey(expected.getItem()).toString()),"Advanced item ID missing");
        if(index%6==3){check(text.contains("Tooltip Test Gem")&&text.contains("Preserved trade lore"),"Custom name or lore missing");}
        if(index%6==4)check(text.contains("Unbreaking II"),"Enchantment tooltip missing");
        event.getGuiGraphics().flush();String file=String.format("tooltip-scale-%d-item-%d.png",index<6?2:3,index%6);
        try(var image=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){image.writeToFile(out.resolve(file));}
        evidence.add(Map.of("scale",index<6?2:3,"component",100+index%6,"item",BuiltInRegistries.ITEM.getKey(expected.getItem()).toString(),"count",expected.getCount(),"text",lines,"popups",popups,"image",file));rendered=true;
    }
    static void prepare(Minecraft mc) {
        try {
            var server=mc.getSingleplayerServer();var player=server.getPlayerList().getPlayer(mc.player.getUUID());
            var tag=NpcClientVerification.fixture("55309ed8-f269-48ca-87af-96700a5f81f8");tag.putUUID("UUID",UUID.randomUUID());
            var npc=(noppes.npcs.entity.EntityNPCInterface)EntityType.loadEntityRecursive(tag,player.serverLevel(),e->e);npc.setPos(player.getX()+2,player.getY(),player.getZ());
            npcId=npc.getUUID();player.serverLevel().addFreshEntity(npc);player.getInventory().clearContent();
            var brass=BuiltInRegistries.ITEM.get(ResourceLocation.parse("create:brass_ingot"));var mechanism=BuiltInRegistries.ITEM.get(ResourceLocation.parse("create:precision_mechanism"));
            check(brass!=Items.AIR&&mechanism!=Items.AIR,"Modded tooltip fixtures missing");
            costs=List.of(new ItemStack(Items.EMERALD,5),new ItemStack(brass,2),new ItemStack(Items.COAL));
            var gem=new ItemStack(Items.DIAMOND);gem.set(DataComponents.CUSTOM_NAME,Component.literal("Tooltip Test Gem"));gem.set(DataComponents.LORE,new ItemLore(List.of(Component.literal("Preserved trade lore"))));
            var armour=new ItemStack(Items.IRON_CHESTPLATE);armour.enchant(server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.UNBREAKING),2);
            sales=List.of(gem,armour,new ItemStack(mechanism,2));var recipe=new CompoundTag();
            for(int i=0;i<3;i++){player.getInventory().items.set(i,costs.get(i).copy());recipe.put("buy"+(char)('A'+i),costs.get(i).save(player.registryAccess()));recipe.put("sell"+(char)('A'+i),sales.get(i).save(player.registryAccess()));}
            var trades=new ListTag();trades.add(recipe);npc.getPersistentData().getCompound(FlashNpcCompatibility.MARKER).put("trades",trades);player.getInventory().setChanged();
            FlashNpcCompatibility.Native.openTrades(player,npc);
        }catch(Throwable failure){serverFailure=failure;}
    }
    static void verifyPurchase(Minecraft mc) {
        try {
            var player=mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());
            for(var cost:costs)check(player.getInventory().items.stream().noneMatch(s->ItemStack.isSameItemSameComponents(s,cost)),"Purchase cost not consumed");
            for(var sale:sales)check(player.getInventory().items.stream().filter(s->ItemStack.isSameItemSameComponents(s,sale)).mapToInt(ItemStack::getCount).sum()==sale.getCount(),"Purchase output or its data changed");
            player.serverLevel().getEntity(npcId).discard();purchasePassed=true;
        }catch(Throwable failure){serverFailure=failure;}
    }
}
