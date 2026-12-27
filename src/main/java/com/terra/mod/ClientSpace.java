package com.terra.mod;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** The 3D star map and the colored haze on each planet. */
@Mod.EventBusSubscriber(modid = "terra", value = Dist.CLIENT)
public final class ClientSpace {
    static int here = -1;
    private static final ResourceLocation GLOBE = new ResourceLocation("terra", "globe");

    static void open() {
        Universe.reload(); // picks up textures added while the game is running
        Minecraft.getInstance().setScreen(new StarScreen());
    }

    static final class StarScreen extends Screen {
        private double yaw = 0.6, pitch = 0.3, zoom = 1, dragged;
        private int star, selected = -1;

        StarScreen() { super(Component.literal("Universe")); }

        /** Screen position and depth. Far stars are pulled closer so they fit. */
        private double[] project(Universe.Star s) {
            double d = s.ly() <= 14 ? s.ly() : 14 + Math.log(s.ly() / 14) * 2.5;
            double ra = s.ra() / 24 * Math.PI * 2, dec = Math.toRadians(s.dec());
            double x = d * Math.cos(dec) * Math.cos(ra), y = d * Math.sin(dec), z = d * Math.cos(dec) * Math.sin(ra);
            double x2 = x * Math.cos(yaw) - z * Math.sin(yaw), z2 = x * Math.sin(yaw) + z * Math.cos(yaw);
            double y2 = y * Math.cos(pitch) - z2 * Math.sin(pitch), z3 = y * Math.sin(pitch) + z2 * Math.cos(pitch);
            double scale = height / 40.0 * zoom;
            return new double[]{width * 0.36 + x2 * scale, height / 2.0 - y2 * scale, z3};
        }

        private static int color(Universe.Star s) {
            return s.type().startsWith("M") ? 0xFFFF7A5A : s.type().startsWith("K") ? 0xFFFFB060
                    : s.type().startsWith("G") ? 0xFFFFE680 : 0xFFDDE8FF;
        }

        private double spin;
        private int shownSize;
        private double shownSpin = -1;

        private void select(int body) {
            selected = body;
            shownSpin = -1; // redraw
        }

        /** Level of detail: a small picture while you drag, a sharp one when you let go. */
        private void globe(GuiGraphics g, int cx, int cy, int across) {
            int size = dragged > 4 ? 128 : 384;
            if (size != shownSize || spin != shownSpin) {
                int[] px = Universe.globe(selected, size, spin);
                NativeImage img = new NativeImage(size, size, true);
                for (int i = 0; i < px.length; i++) { // ARGB -> ABGR
                    int c = px[i];
                    img.setPixelRGBA(i % size, i / size, c & 0xFF00FF00 | (c & 0xFF) << 16 | (c >> 16 & 0xFF));
                }
                Minecraft.getInstance().getTextureManager().register(GLOBE, new DynamicTexture(img));
                shownSize = size;
                shownSpin = spin;
            }
            RenderSystem.enableBlend();
            g.blit(GLOBE, cx - across / 2, cy - across / 2, across, across, 0, 0, size, size, size, size);
        }

        /** Bodies of the chosen star, listed down the right side. */
        private int rowY(int row) { return 24 + row * 12; }

        @Override public void render(GuiGraphics g, int mx, int my, float pt) {
            g.fill(0, 0, width, height, 0xFF03040C);
            java.util.Random sky = new java.util.Random(7); // faint background stars
            for (int i = 0; i < 300; i++) {
                int x = sky.nextInt(Math.max(1, width)), y = sky.nextInt(Math.max(1, height));
                g.fill(x, y, x + 1, y + 1, sky.nextInt(5) == 0 ? 0xFF8890B0 : 0xFF404460);
            }
            if (selected >= 0) globe(g, (int) (width * 0.36), height / 2, (int) Math.min(height * 0.95, width * 0.68));
            for (int i = 0; selected < 0 && i < Universe.STARS.size(); i++) {
                Universe.Star s = Universe.STARS.get(i);
                double[] p = project(s);
                int x = (int) p[0], y = (int) p[1], r = i == star ? 3 : 2;
                if (x < 0 || x > width * 0.7 || y < 0 || y > height) continue;
                g.fill(x - r, y - r, x + r, y + r, color(s));
                if (i == star || zoom > 1.6 || Math.hypot(mx - x, my - y) < 6) g.drawString(font, s.name(), x + 5, y - 4, 0xC0C8E0);
            }
            int left = (int) (width * 0.72), row = 0;
            g.drawString(font, Universe.STARS.get(star).name(), left, 8, 0xFFFFFF);
            for (int i = 0; i < Universe.BODIES.size(); i++) {
                Universe.Body b = Universe.BODIES.get(i);
                if (b.star() != star) continue;
                String label = (b.kind() == Universe.Kind.STAR ? "* " : "  ") + b.name() + (b.status().equals("candidate") ? " (?)" : "");
                g.drawString(font, label, left, rowY(row++), i == selected ? 0xFFDD55 : 0xC0C8E0);
            }
            if (selected >= 0) {
                Universe.Body b = Universe.BODIES.get(selected);
                int y = rowY(row) + 4;
                for (var line : font.split(Component.literal(b.note()), width - left - 6)) {
                    g.drawString(font, line, left, y, 0x9AA4C0);
                    y += 10;
                }
                g.fill(left, height - 24, left + 80, height - 8, 0xFF2A5A3A);
                g.drawString(font, "Travel there", left + 8, height - 20, 0xFFFFFF);
                g.drawString(font, "Texture: " + Universe.fileName(b) + ".png", left, height - 36, 0x606880);
                g.fill(6, 6, 56, 20, 0xFF23304A);
                g.drawString(font, "< Stars", 12, 9, 0xFFFFFF);
            }
            g.drawString(font, selected >= 0 ? "Drag: spin the planet" : "Drag: rotate   Scroll: zoom   Click a star", 6, height - 12, 0x808AA8);
        }

        @Override public boolean mouseScrolled(double mx, double my, double delta) {
            zoom = Mth.clamp(zoom * Math.pow(1.2, delta), 0.5, 8);
            return true;
        }

        @Override public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
            if (selected >= 0) spin = (spin - dx * 0.002 + 1) % 1;
            else {
                yaw += dx * 0.01;
                pitch = Mth.clamp(pitch + dy * 0.01, -1.5, 1.5);
            }
            dragged += Math.abs(dx) + Math.abs(dy);
            return true;
        }

        @Override public boolean mouseClicked(double mx, double my, int button) { dragged = 0; return true; }

        @Override public boolean mouseReleased(double mx, double my, int button) {
            if (dragged > 4) { dragged = 0; return true; }
            if (selected >= 0 && mx < 56 && my < 20) { selected = -1; return true; }
            int left = (int) (width * 0.72);
            if (selected >= 0 && mx >= left && mx < left + 80 && my >= height - 24) {
                Net.sendTravel(selected);
                onClose();
                return true;
            }
            if (mx >= left) {
                int row = 0;
                for (int i = 0; i < Universe.BODIES.size(); i++)
                    if (Universe.BODIES.get(i).star() == star) {
                        if (my >= rowY(row) && my < rowY(row) + 12) select(i);
                        row++;
                    }
                return true;
            }
            for (int i = 0; selected < 0 && i < Universe.STARS.size(); i++) {
                double[] p = project(Universe.STARS.get(i));
                if (Math.hypot(mx - p[0], my - p[1]) < 6) { star = i; selected = -1; return true; }
            }
            return true;
        }

        @Override public boolean isPauseScreen() { return false; }
    }

    @SubscribeEvent public static void haze(ViewportEvent.ComputeFogColor e) {
        if (here < 0 || Minecraft.getInstance().level == null) return;
        Universe.Kind k = Universe.BODIES.get(here).kind();
        int c = switch (k) {
            case MARS -> 0xC08A68; case VENUS -> 0xD8B060; case LAVA -> 0x501A10; case ROCK -> 0x050508;
            case ICE -> 0x9FB8D8; case TEMPERATE -> 0x8090B0; default -> -1;
        };
        if (c < 0) return;
        e.setRed((c >> 16 & 255) / 255f);
        e.setGreen((c >> 8 & 255) / 255f);
        e.setBlue((c & 255) / 255f);
    }
}
