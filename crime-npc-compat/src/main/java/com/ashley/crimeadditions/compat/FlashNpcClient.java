package com.ashley.crimeadditions.compat;
import java.lang.reflect.Field;
import java.util.List;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

/** Optional client presentation for migrated NPC dialogue, archived skins and trade items. */
@EventBusSubscriber(modid="crimeadditions",value=Dist.CLIENT)
public final class FlashNpcClient {
    public static void installServerSkins(byte[] raw) {
        try {Native.connection();Native.install(FlashNpcSkinData.decode(raw));}
        catch(Exception error){throw new IllegalStateException("Cannot install server's archived NPC skins",error);}
    }
    public static int serverSkinCount(){return Native.serverSkinCount;}
    @SubscribeEvent public static void logout(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
        if(ModList.get().isLoaded("customnpcs"))Native.clear();
    }
    @SubscribeEvent public static void tick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
        if(ModList.get().isLoaded("customnpcs")) {
            Native.seedCache();Native.color(net.minecraft.client.Minecraft.getInstance().screen);
        }
    }
    @SubscribeEvent public static void render(ScreenEvent.Render.Pre event) {
        if(ModList.get().isLoaded("customnpcs"))Native.color(event.getScreen());
    }
    @SubscribeEvent public static void renderTradeTooltip(ScreenEvent.Render.Post event) {
        var stack=tradeTooltipStack(event.getScreen(),event.getMouseX(),event.getMouseY());
        if(stack.isEmpty())return;
        var graphics=event.getGuiGraphics();
        graphics.pose().pushPose();
        try {
            // CustomNPCs uses component IDs as depth offsets, including the Trade buttons.
            graphics.pose().translate(0,0,Native.tradeTooltipDepth(event.getScreen()));
            graphics.renderTooltip(net.minecraft.client.Minecraft.getInstance().font,stack,event.getMouseX(),event.getMouseY());
        }finally{graphics.pose().popPose();}
    }
    /** Screen-space hit testing uses the same hover boxes as the installed item renderer. */
    public static net.minecraft.world.item.ItemStack tradeTooltipStack(net.minecraft.client.gui.screens.Screen screen,int mouseX,int mouseY) {
        if(!ModList.get().isLoaded("customnpcs"))return net.minecraft.world.item.ItemStack.EMPTY;
        return Native.tradeTooltipStack(screen,mouseX,mouseY);
    }
    public static void applyPresentation(net.minecraft.client.gui.screens.Screen screen){Native.color(screen);}
    public static void applyPresentation(net.minecraft.client.gui.screens.Screen screen,net.minecraft.nbt.CompoundTag data){Native.presentations.put(screen,data.copy());Native.color(screen);}
    public static net.minecraft.resources.ResourceLocation archivedTexture(net.minecraft.world.entity.Entity npc) {
        if(!ModList.get().isLoaded("customnpcs"))return null;
        if(!npc.getPersistentData().contains(FlashNpcCompatibility.MARKER)&&!npc.getPersistentData().contains("crimeadditions:flashnpc_geometry"))return null;
        Native.seedCache();return Native.texture(npc);
    }
    private static final class Native {
        static int tradeTooltipDepth(net.minecraft.client.gui.screens.Screen screen) {
            var gui=(noppes.npcs.client.gui.custom.GuiCustom)screen;
            int depth=0;
            for(var component:gui.guiWrapper.getComponents())if(component.getVisible())depth=Math.max(depth,component.getID());
            return depth;
        }
        static net.minecraft.world.item.ItemStack tradeTooltipStack(net.minecraft.client.gui.screens.Screen screen,int mouseX,int mouseY) {
            if(!(screen instanceof noppes.npcs.client.gui.custom.GuiCustom gui)||gui.guiWrapper==null||gui.guiWrapper.getID()!=FlashNpcCompatibility.Native.TRADE_GUI||gui.subgui!=null)
                return net.minecraft.world.item.ItemStack.EMPTY;
            // Explicit component help already renders natively; preserve it without a second popup.
            if(gui.hoverText!=null&&!gui.hoverText.isEmpty())return net.minecraft.world.item.ItemStack.EMPTY;
            int x=mouseX-gui.getTotalGuiLeft(),y=mouseY-gui.getTotalGuiTop();
            for(var component:gui.guiWrapper.getComponents()) {
                if(!(component instanceof noppes.npcs.api.wrapper.gui.CustomGuiItemRendererWrapper item)||!item.getVisible()||!item.hasStack()||item.hasHoverText())continue;
                if(x>=item.getPosX()&&y>=item.getPosY()&&x<item.getPosX()+item.getWidth()&&y<item.getPosY()+item.getHeight())
                    return item.getStack().getMCItemStack();
            }
            return net.minecraft.world.item.ItemStack.EMPTY;
        }
        private static boolean seeded;
        private static int serverSkinCount;
        private static net.minecraft.client.multiplayer.ClientPacketListener connection;
        private static final java.util.Set<net.minecraft.resources.ResourceLocation> owned=new java.util.HashSet<>();
        private static final java.util.Map<String,net.minecraft.resources.ResourceLocation> textures=new java.util.HashMap<>();
        static void connection() {
            var minecraft=net.minecraft.client.Minecraft.getInstance();
            if(connection==minecraft.getConnection())return;
            clear();connection=minecraft.getConnection();
        }
        static void clear() {
            var minecraft=net.minecraft.client.Minecraft.getInstance();
            for(var location:owned)minecraft.getTextureManager().release(location);
            owned.clear();textures.clear();presentations.clear();shown.clear();seeded=false;serverSkinCount=0;connection=null;
        }
        static void install(List<FlashNpcSkinData.Asset> assets)throws Exception {
            var minecraft=net.minecraft.client.Minecraft.getInstance();
            var fallbackLocation=net.minecraft.resources.ResourceLocation.parse("crimeadditions:flashnpc_source_steve");
            var parser=new noppes.npcs.shared.client.util.ImageDownloadAlt(null,"",fallbackLocation,fallbackLocation,true,null);
            java.util.Map<net.minecraft.resources.ResourceLocation,com.mojang.blaze3d.platform.NativeImage> decoded=new java.util.LinkedHashMap<>();
            try {
                for(var asset:assets) {
                    var location=asset.url().isEmpty()?fallbackLocation:net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("crimeadditions","flashnpc_skin/"+asset.hash());
                    if(decoded.containsKey(location))continue;
                    var pixels=com.mojang.blaze3d.platform.NativeImage.read(asset.png());
                    decoded.put(location,asset.url().isEmpty()?pixels:parser.parseUserSkin(pixels));
                }
                for(var entry:decoded.entrySet()) {
                    minecraft.getTextureManager().register(entry.getKey(),new net.minecraft.client.renderer.texture.DynamicTexture(entry.getValue()));owned.add(entry.getKey());
                }
                decoded.clear();
                textures.clear();
                for(var asset:assets)if(!asset.url().isEmpty())textures.put(asset.url(),net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("crimeadditions","flashnpc_skin/"+asset.hash()));
                seeded=true;serverSkinCount=assets.size()-1;
                org.slf4j.LoggerFactory.getLogger(FlashNpcClient.class).info("[FlashNPC skins] Installed {} URL skins and source fallback supplied by the server",serverSkinCount);
            }finally{for(var pixels:decoded.values())pixels.close();}
        }
        static net.minecraft.resources.ResourceLocation texture(net.minecraft.world.entity.Entity entity) {
            return textures.get(((noppes.npcs.entity.EntityNPCInterface)entity).display.getSkinUrl());
        }
        static void seedCache() {
            connection();
            if(seeded)return;
            var minecraft=net.minecraft.client.Minecraft.getInstance();
            java.nio.file.Path folder=minecraft.gameDirectory.toPath().resolve("flashnpc-skins"),manifest=folder.resolve("manifest.json");
            if(!java.nio.file.Files.exists(manifest)){seeded=true;return;}
            try {
                var entries=com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(manifest)).getAsJsonArray();
                java.util.Map<String,byte[]> checked=new java.util.LinkedHashMap<>();
                java.util.Map<String,String> urls=new java.util.LinkedHashMap<>();
                for(var entry:entries) {
                    var row=entry.getAsJsonObject();String hash=row.get("sha256").getAsString(),url=row.get("url").getAsString();
                    if(!hash.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Invalid private skin recovery hash");
                    byte[] raw=java.nio.file.Files.readAllBytes(folder.resolve(hash+".png"));
                    if(!java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(raw)).equals(hash))throw new IllegalStateException("Skin recovery file changed");
                    if(urls.containsKey(url)&&!urls.get(url).equals(hash))throw new IllegalStateException("Conflicting archived skins for URL");
                    urls.put(url,hash);checked.put(hash,raw);
                }
                // The native downloader refreshes URLs and rewrites shared caches.
                // Use its installed legacy conversion API with private owned textures instead.
                var fallbackLocation=net.minecraft.resources.ResourceLocation.parse("crimeadditions:flashnpc_source_steve");
                var parser=new noppes.npcs.shared.client.util.ImageDownloadAlt(null,"",fallbackLocation,fallbackLocation,true,null);
                for(var entry:checked.entrySet()) {
                    var location=net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("crimeadditions","flashnpc_skin/"+entry.getKey());
                    var pixels=parser.parseUserSkin(com.mojang.blaze3d.platform.NativeImage.read(entry.getValue()));
                    minecraft.getTextureManager().register(location,new net.minecraft.client.renderer.texture.DynamicTexture(pixels));
                    owned.add(location);
                }
                urls.forEach((url,hash)->textures.put(url,net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("crimeadditions","flashnpc_skin/"+hash)));
                var fallback=com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(folder.resolve("fallback.json"))).getAsJsonObject();
                byte[] classic=java.nio.file.Files.readAllBytes(folder.resolve("source-steve.png"));
                if(!java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(classic)).equals(fallback.get("sha256").getAsString()))throw new IllegalStateException("Source fallback skin recovery file changed");
                minecraft.getTextureManager().register(net.minecraft.resources.ResourceLocation.parse("crimeadditions:flashnpc_source_steve"),new net.minecraft.client.renderer.texture.DynamicTexture(com.mojang.blaze3d.platform.NativeImage.read(classic)));
                owned.add(net.minecraft.resources.ResourceLocation.parse("crimeadditions:flashnpc_source_steve"));
                seeded=true;
            }catch(Exception error){throw new IllegalStateException("Cannot install private Flash NPC skin recovery cache",error);}
        }
        private static Field dialogField,linesField;
        private static final java.util.Map<net.minecraft.client.gui.screens.Screen,String> shown=new java.util.WeakHashMap<>();
        private static final java.util.Map<net.minecraft.client.gui.screens.Screen,net.minecraft.nbt.CompoundTag> presentations=new java.util.WeakHashMap<>();
        static void color(net.minecraft.client.gui.screens.Screen screen) {
            if(!(screen instanceof noppes.npcs.client.gui.player.GuiDialogInteract))return;
            try {
                if(dialogField==null) {
                    dialogField=screen.getClass().getDeclaredField("dialog");dialogField.setAccessible(true);
                    linesField=screen.getClass().getDeclaredField("lines");linesField.setAccessible(true);
                }
                var dialog=(noppes.npcs.controllers.data.Dialog)dialogField.get(screen);
                if(!dialog.title.startsWith("crimeadditions:flashnpc:"))return;
                if(dialog.title.equals(shown.get(screen)))return;
                com.google.gson.JsonObject presentation;
                if(dialog.title.startsWith("crimeadditions:flashnpc:v3:")){
                    var data=presentations.get(screen);if(data==null)return;presentation=new com.google.gson.JsonObject();presentation.addProperty("name",data.getString("name"));presentation.addProperty("player",data.getString("player"));presentation.addProperty("color",data.getInt("color"));var entries=new com.google.gson.JsonArray();
                    for(var raw:data.getList("lines",10)){var line=(net.minecraft.nbt.CompoundTag)raw;var entry=new com.google.gson.JsonObject();entry.addProperty("npc",line.getBoolean("npc"));entry.addProperty("text",line.getString("text"));entries.add(entry);}presentation.add("lines",entries);
                }else if(dialog.title.startsWith("crimeadditions:flashnpc:v2:"))presentation=com.google.gson.JsonParser.parseString(new String(java.util.Base64.getDecoder().decode(dialog.title.substring("crimeadditions:flashnpc:v2:".length())),java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();else return;
                int color=presentation.get("color").getAsInt();String name=presentation.get("name").getAsString(),player=presentation.get("player").getAsString();
                @SuppressWarnings("unchecked") var lines=(List<noppes.npcs.client.TextBlockClient>)linesField.get(screen);
                lines.clear();
                int index=0;
                for(var entry:presentation.getAsJsonArray("lines")) {
                    var line=entry.getAsJsonObject();boolean npc=line.get("npc").getAsBoolean();
                    String text=line.get("text").getAsString().replace("@npc",name).replace("@p",player);
                    lines.add(new noppes.npcs.client.TextBlockClient(npc?name:player,text,280,(index++&1)==0?color:0xffffff));
                }
                shown.put(screen,dialog.title);
                screen.init(net.minecraft.client.Minecraft.getInstance(),screen.width,screen.height);
            }catch(ReflectiveOperationException error){throw new IllegalStateException("Installed CustomNPCs dialog renderer changed; Flash color adapter requires update",error);}
        }
    }
}
