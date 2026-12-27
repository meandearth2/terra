package com.terra.mod;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

@Mod.EventBusSubscriber(modid = "terra", value = Dist.CLIENT)
public final class ClientMap {
    static int[] marker; // {x, z}
    private static final ResourceLocation TEX = new ResourceLocation("terra", "world_map");
    static final KeyMapping TP = new KeyMapping("key.terra.teleport", InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_K, "key.categories.terra");

    @Mod.EventBusSubscriber(modid = "terra", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Keys {
        @SubscribeEvent public static void keys(RegisterKeyMappingsEvent e) { e.register(TP); }
    }

    static void open(Net.MapData data) {
        NativeImage img = new NativeImage(Net.MW, Net.MH, false);
        for (int y = 0; y < Net.MH; y++) for (int x = 0; x < Net.MW; x++) {
            int c = data.colors()[y * Net.MW + x]; // RGB -> ABGR
            img.setPixelRGBA(x, y, 0xFF000000 | (c & 0xFF) << 16 | (c & 0xFF00) | (c >> 16 & 0xFF));
        }
        Minecraft.getInstance().getTextureManager().register(TEX, new DynamicTexture(img));
        Minecraft.getInstance().setScreen(new MapScreen(data.blocksPerPixel()));
    }

    static final class MapScreen extends Screen {
        private final double bpp;
        private double zoom = 1, cx = Net.MW / 2.0, cy = Net.MH / 2.0; // view center in map pixels
        private long lastClick;

        MapScreen(double bpp) { super(Component.literal("World Map")); this.bpp = bpp; }

        private double scale() { return Math.min(width / (double) Net.MW, height / (double) Net.MH) * zoom; }
        private int sx(double px) { return (int) (width / 2.0 + (px - cx) * scale()); }
        private int sy(double py) { return (int) (height / 2.0 + (py - cy) * scale()); }

        private void dot(GuiGraphics g, double bx, double bz, int color) {
            int x = sx(bx / bpp + Net.MW / 2.0), y = sy(bz / bpp + Net.MH / 2.0);
            g.fill(x - 3, y - 3, x + 3, y + 3, color);
        }

        @Override public void render(GuiGraphics g, int mx, int my, float pt) {
            renderBackground(g);
            int w = (int) (Net.MW * scale()), h = (int) (Net.MH * scale());
            g.blit(TEX, sx(0), sy(0), w, h, 0, 0, Net.MW, Net.MH, Net.MW, Net.MH);
            var p = minecraft.player;
            dot(g, p.getX(), p.getZ(), 0xFFFFFFFF);
            if (marker != null) dot(g, marker[0], marker[1], 0xFFFF3030);
            g.drawString(font, "Scroll: zoom   Drag: pan   Double-click: marker   K: teleport (cheats)", 6, 6, 0xFFFFFF);
        }

        @Override public boolean mouseScrolled(double mx, double my, double delta) {
            zoom = Mth.clamp(zoom * Math.pow(1.25, delta), 0.5, 32);
            return true;
        }

        @Override public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
            cx -= dx / scale(); cy -= dy / scale();
            return true;
        }

        @Override public boolean mouseClicked(double mx, double my, int button) {
            long now = System.currentTimeMillis();
            if (button == 0 && now - lastClick < 300) {
                double px = cx + (mx - width / 2.0) / scale(), py = cy + (my - height / 2.0) / scale();
                if (px >= 0 && py >= 0 && px < Net.MW && py < Net.MH)
                    marker = new int[]{(int) ((px - Net.MW / 2.0) * bpp), (int) ((py - Net.MH / 2.0) * bpp)};
            }
            lastClick = now;
            return true;
        }

        @Override public boolean keyPressed(int key, int scan, int mods) {
            if (TP.matches(key, scan) && marker != null) {
                Net.sendTeleport(marker[0], marker[1]);
                onClose();
                return true;
            }
            return super.keyPressed(key, scan, mods);
        }

        @Override public boolean isPauseScreen() { return false; }
    }

    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent e) {
        Minecraft mc = Minecraft.getInstance();
        if (e.phase != TickEvent.Phase.END || mc.player == null || mc.level == null) return;
        while (TP.consumeClick()) if (marker != null) Net.sendTeleport(marker[0], marker[1]);
        if (marker == null || mc.isPaused() || mc.player.tickCount % 10 != 0) return;
        double dx = marker[0] - mc.player.getX(), dz = marker[1] - mc.player.getZ(), d = Math.hypot(dx, dz);
        for (int i = 2; i < Math.min(d, 40); i += 2) { // trail of sparks toward the marker
            double x = mc.player.getX() + dx / d * i, z = mc.player.getZ() + dz / d * i;
            int y = mc.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING,
                    Mth.floor(x), Mth.floor(z));
            mc.level.addParticle(ParticleTypes.END_ROD, x, y + 0.5, z, 0, 0.01, 0);
        }
    }

    @SubscribeEvent public static void hud(RenderGuiOverlayEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (marker == null || mc.player == null || !e.getOverlay().id().equals(VanillaGuiOverlay.HOTBAR.id())) return;
        double dx = marker[0] - mc.player.getX(), dz = marker[1] - mc.player.getZ();
        float turn = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-dx, dz)) - mc.player.getYRot());
        String dir = Math.abs(turn) < 20 ? "ahead" : Math.abs(turn) > 160 ? "behind" : turn > 0 ? "turn right" : "turn left";
        e.getGuiGraphics().drawCenteredString(mc.font, "Marker: " + (int) Math.hypot(dx, dz) + " m, " + dir,
                e.getWindow().getGuiScaledWidth() / 2, 8, 0xFFDD55);
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut e) { marker = null; ClientSpace.here = -1; }
}
