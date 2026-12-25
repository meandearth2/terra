package com.terra.mod;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLConnection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import javax.imageio.ImageIO;

/** Real sea floor depths from the free Terrain Tiles dataset on AWS. Downloaded once (zoom 4). */
public final class Bathymetry {
    private static final int ZOOM = 4, N = 1 << ZOOM, SIZE = N * 256;
    private final short[] meters = new short[SIZE * SIZE];

    @SuppressWarnings("deprecation")
    public Bathymetry(Path cache) throws IOException {
        Files.createDirectories(cache);
        for (int tx = 0; tx < N; tx++) {
            System.out.println("[Terra] sea floor data " + (100 * tx / N) + "%");
            for (int ty = 0; ty < N; ty++) {
                Path file = cache.resolve(tx + "_" + ty + ".png");
                if (!Files.exists(file)) {
                    URLConnection c = new URL("https://s3.amazonaws.com/elevation-tiles-prod/terrarium/"
                            + ZOOM + "/" + tx + "/" + ty + ".png").openConnection();
                    c.setConnectTimeout(10_000);
                    c.setReadTimeout(20_000);
                    Path part = cache.resolve("download.part");
                    try (InputStream in = c.getInputStream()) {
                        Files.copy(in, part, StandardCopyOption.REPLACE_EXISTING);
                    }
                    Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
                }
                BufferedImage img = ImageIO.read(file.toFile());
                for (int y = 0; y < 256; y++) for (int x = 0; x < 256; x++) {
                    int rgb = img.getRGB(x, y);
                    meters[(ty * 256 + y) * SIZE + tx * 256 + x] =
                            (short) (((rgb >> 16 & 255) * 256 + (rgb >> 8 & 255)) - 32768);
                }
            }
        }
    }

    private int at(int x, int y) {
        return meters[Math.max(0, Math.min(SIZE - 1, y)) * SIZE + Math.floorMod(x, SIZE)];
    }

    /** u runs west to east, v north to south (both 0..1, equirectangular). Tiles are Web Mercator. */
    public double depth(double u, double v) {
        double lat = Math.toRadians(Math.max(-85, Math.min(85, 90 - v * 180)));
        double gx = u * SIZE - 0.5;
        double gy = (1 - Math.log(Math.tan(lat) + 1 / Math.cos(lat)) / Math.PI) / 2 * SIZE - 0.5;
        int x = (int) Math.floor(gx), y = (int) Math.floor(gy);
        double tx = gx - x, ty = gy - y;
        return (at(x, y) * (1 - tx) + at(x + 1, y) * tx) * (1 - ty)
                + (at(x, y + 1) * (1 - tx) + at(x + 1, y + 1) * tx) * ty;
    }
}
