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

    /** Fixed logical canvas scales rendering and pointer input together at every GUI scale. */
public class FlashNpcEditorCanvas extends Screen {
        protected final List<Label> labels=new ArrayList<>();protected record Label(int x,int y,String text,int colour){}
        protected FlashNpcEditorCanvas(String title){super(Component.literal(title));}
        protected Button button(int x,int y,int width,String title,Runnable click){return addRenderableWidget(Button.builder(Component.literal(title),b->click.run()).bounds(x,y,width,20).build());}
        protected void label(int x,int y,String text,int colour){labels.add(new Label(x,y,text,colour));}
        protected EditBox edit(int x,int y,int width,String value,int limit,Consumer<String> change){var field=new EditBox(font,x,y,width,20,Component.literal(value));field.setMaxLength(limit);field.setValue(value);field.setResponder(change);addRenderableWidget(field);return field;}
        protected MultiLineEditBox multiline(int x,int y,int width,int height,String value,Consumer<String> change){return multiline(x,y,width,height,value,16384,change);}
        protected MultiLineEditBox multiline(int x,int y,int width,int height,String value,int limit,Consumer<String> change){var field=new ScaledMultiLineEditBox(x,y,width,height);field.setCharacterLimit(limit);field.setValue(value);field.setValueListener(change);addRenderableWidget(field);return field;}
        /** GuiGraphics scissors use screen coordinates, independently of the pose's canvas transform. */
        private final class ScaledMultiLineEditBox extends MultiLineEditBox {
            ScaledMultiLineEditBox(int x,int y,int width,int height){super(FlashNpcEditorCanvas.this.font,x,y,width,height,Component.literal(""),Component.literal("Editable text"));}
            @Override public void renderWidget(GuiGraphics g,int x,int y,float delta){
                if(!visible)return;renderBackground(g);
                g.enableScissor((int)Math.floor(screenX(getX()+1)),(int)Math.floor(screenY(getY()+1)),(int)Math.ceil(screenX(getX()+getWidth()-1)),(int)Math.ceil(screenY(getY()+getHeight()-1)));
                g.pose().pushPose();
                try{g.pose().translate(0,-scrollAmount(),0);renderContents(g,x,y,delta);}
                finally{g.pose().popPose();g.disableScissor();}
                renderDecorations(g);
            }
        }
        private double scale(){return Math.min(width/640.0,height/480.0);}private double left(){return (width-640*scale())/2;}private double top(){return (height-480*scale())/2;}
        public double pointerX(double x){return (x-left())/scale();}public double pointerY(double y){return (y-top())/scale();}
        public double screenX(double x){return left()+x*scale();}public double screenY(double y){return top()+y*scale();}
        @Override public final void render(GuiGraphics g,int x,int y,float delta){g.pose().pushPose();g.pose().translate(left(),top(),0);g.pose().scale((float)scale(),(float)scale(),1);draw(g,(int)pointerX(x),(int)pointerY(y),delta);g.pose().popPose();}
        protected void background(GuiGraphics g){g.fill(0,0,640,480,0xff18202a);}
        @Override public void renderBackground(GuiGraphics g,int x,int y,float delta){}
        protected void draw(GuiGraphics g,int x,int y,float delta){background(g);for(var label:labels)g.drawString(font,label.text,label.x,label.y,label.colour,false);super.render(g,x,y,delta);}
        @Override public boolean mouseClicked(double x,double y,int b){return super.mouseClicked(pointerX(x),pointerY(y),b);}
        @Override public boolean mouseReleased(double x,double y,int b){return super.mouseReleased(pointerX(x),pointerY(y),b);}
        @Override public boolean mouseDragged(double x,double y,int b,double dx,double dy){return super.mouseDragged(pointerX(x),pointerY(y),b,dx/scale(),dy/scale());}
        @Override public boolean mouseScrolled(double x,double y,double dx,double dy){return super.mouseScrolled(pointerX(x),pointerY(y),dx,dy);}
        @Override public boolean isPauseScreen(){return false;}
    }
