package com.terra.mod;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import javax.imageio.ImageIO;

/** The built-in satellite photo of Earth, used for Gaia's map and land cover. */
public final class EarthColors {
    public enum Cover { OCEAN, ICE, DESERT, DRY, GRASS, FOREST }
    private static BufferedImage img;

    public static synchronized int rgb(double u, double v) {
        if (img == null) {
            try (InputStream in = EarthColors.class.getResourceAsStream("/earth_colors.jpg")) {
                img = ImageIO.read(in);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        int x = Math.floorMod((int) (u * img.getWidth()), img.getWidth());
        int y = Math.max(0, Math.min(img.getHeight() - 1, (int) (v * img.getHeight())));
        return img.getRGB(x, y) & 0xFFFFFF;
    }

    public static Cover cover(double u, double v) {
        int c = rgb(u, v), r = c >> 16, g = c >> 8 & 255, b = c & 255;
        if (b > r + 8 && b > g) return Cover.OCEAN;
        if (Math.min(r, Math.min(g, b)) > 165) return Cover.ICE;
        if (r > 145 && r >= g) return Cover.DESERT;
        if (r > g) return Cover.DRY;
        return g < 78 ? Cover.FOREST : Cover.GRASS;
    }
}
