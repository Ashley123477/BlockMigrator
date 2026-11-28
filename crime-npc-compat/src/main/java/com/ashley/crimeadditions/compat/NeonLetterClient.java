package com.ashley.crimeadditions.compat;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.DyeColor;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;

@EventBusSubscriber(modid="crimeadditions",value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
public final class NeonLetterClient {
    @SubscribeEvent public static void setup(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event){event.enqueueWork(()->{for(var block:NeonLetters.GLYPHS.values())net.minecraft.client.renderer.item.ItemProperties.register(block.get().asItem(),net.minecraft.resources.ResourceLocation.parse("crimeadditions:neon_color"),(stack,level,entity,seed)->{var props=stack.get(DataComponents.BLOCK_STATE);return DyeColor.byName(props==null?"white":props.properties().getOrDefault("color","white"),DyeColor.WHITE).getId();});});}
    public static int tint(DyeColor colour){return NeonLetters.SOURCE_COLOURS.contains(colour)?-1:colour.getTextureDiffuseColor();}
    @SubscribeEvent public static void blocks(RegisterColorHandlersEvent.Block event){for(var block:NeonLetters.GLYPHS.values())event.register((state,level,pos,index)->tint(state.getValue(NeonLetters.Letter.COLOUR)),block.get());}
    @SubscribeEvent public static void items(RegisterColorHandlersEvent.Item event){for(var block:NeonLetters.GLYPHS.values())event.register((stack,index)->{var props=stack.get(DataComponents.BLOCK_STATE);return tint(DyeColor.byName(props==null?"white":props.properties().getOrDefault("color","white"),DyeColor.WHITE));},block.get());}
}
