package com.terra.mod;

import java.awt.Rectangle;
import java.awt.image.DataBuffer;
import java.awt.image.Raster;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.Iterator;
import java.util.concurrent.ConcurrentHashMap;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

/** Cuts a huge equirectangular heightmap into tiles on disk once, then loads them as needed. Plain Java. */
public final class EarthData {
    private static final int TILE = 512, OW = 1024, OH = 512;
    public final int width, height;
    private final boolean signed;
    private final int min, max, sea;
    private final boolean flatOcean;
    private final short[] overview = new short[OW * OH];
    private final Path cache;
    private final java.util.Set<Short> fill = new java.util.HashSet<>();
    private final ConcurrentHashMap<Integer, short[]> tiles = new ConcurrentHashMap<>();

    /** seaOverride: raw pixel value of sea level, or -1 to detect it. */
    public EarthData(Path source, Path cache, int seaOverride) throws IOException {
        this.cache = cache;
        Path meta = cache.resolve("meta.bin");
        String stamp = "v2:" + source.getFileName() + ":" + Files.size(source);
        if (!upToDate(meta, stamp)) convert(source, meta, stamp);
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(meta)))) {
            in.readUTF();
            width = in.readInt(); height = in.readInt();
            signed = in.readBoolean(); min = in.readInt(); max = in.readInt();
            int[] ocean = {in.readInt(), in.readInt(), in.readInt()};
            for (int i = 0; i < overview.length; i++) overview[i] = in.readShort();
            flatOcean = ocean[0] == ocean[1] && ocean[1] == ocean[2];
            if (seaOverride >= 0) sea = seaOverride;
            else if (flatOcean) sea = ocean[0];
            else sea = min + (int) ((max - min) * (10994.0 / 19842)); // assume trench-to-Everest range
        }
        findWaterFill();
        System.out.println("[Terra] heightmap min=" + min + " max=" + max + " sea=" + sea + " waterFill=" + fill);
    }

    private static boolean upToDate(Path meta, String stamp) {
        try (DataInputStream in = new DataInputStream(Files.newInputStream(meta))) {
            return in.readUTF().equals(stamp);
        } catch (IOException e) {
            return false;
        }
    }

    private void convert(Path source, Path meta, String stamp) throws IOException {
        Files.createDirectories(cache);
        Files.deleteIfExists(meta);
        try (ImageInputStream in = ImageIO.createImageInputStream(source.toFile())) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) throw new IOException("Unreadable image: " + source);
            ImageReader r = readers.next();
            r.setInput(in);
            int w = r.getWidth(0), h = r.getHeight(0), lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
            boolean meters = false;
            short[] small = new short[OW * OH];
            // open-ocean sample points: central Pacific, south Atlantic, Indian Ocean
            double[][] points = {{-140, 0}, {-20, -30}, {80, -30}};
            int[] ocean = new int[3];
            for (int top = 0; top < h; top += TILE) {
                System.out.println("[Terra] preparing Earth data " + (100 * top / h) + "%");
                int rows = Math.min(TILE, h - top);
                ImageReadParam param = r.getDefaultReadParam();
                param.setSourceRegion(new Rectangle(0, top, w, rows));
                Raster data = r.read(0, param).getRaster();
                int type = data.getSampleModel().getDataType();
                meters = type == DataBuffer.TYPE_SHORT || type == DataBuffer.TYPE_FLOAT;
                int[] line = new int[w];
                byte[][] out = new byte[(w + TILE - 1) / TILE][TILE * TILE * 2];
                for (int y = 0; y < rows; y++) {
                    data.getSamples(0, y, w, 1, 0, line);
                    for (int x = 0; x < w; x++) {
                        int v = line[x], o = (y * TILE + x % TILE) * 2;
                        lo = Math.min(lo, v); hi = Math.max(hi, v);
                        out[x / TILE][o] = (byte) (v >> 8);
                        out[x / TILE][o + 1] = (byte) v;
                    }
                    for (int oy = 0; oy < OH; oy++)
                        if ((int) ((long) oy * h / OH) == top + y)
                            for (int ox = 0; ox < OW; ox++) small[oy * OW + ox] = (short) line[(int) ((long) ox * w / OW)];
                    for (int i = 0; i < 3; i++)
                        if ((int) ((90 - points[i][1]) / 180 * h) == top + y)
                            ocean[i] = line[(int) ((points[i][0] + 180) / 360 * w)];
                }
                for (int tx = 0; tx < out.length; tx++) Files.write(cache.resolve(tx + "_" + top / TILE + ".bin"), out[tx]);
            }
            r.dispose();
            try (DataOutputStream o = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(meta)))) {
                o.writeUTF(stamp);
                o.writeInt(w); o.writeInt(h);
                o.writeBoolean(meters); o.writeInt(lo); o.writeInt(hi);
                for (int v : ocean) o.writeInt(v);
                for (short v : small) o.writeShort(v);
            }
        }
    }

    /** Some maps fill parts of the ocean with a second value. A value covering 40% of a row is water. */
    private void findWaterFill() {
        for (int y = 0; y < OH; y++) {
            short[] row = java.util.Arrays.copyOfRange(overview, y * OW, (y + 1) * OW);
            java.util.Arrays.sort(row);
            int run = 1;
            for (int x = 1; x < OW; x++) {
                run = row[x] == row[x - 1] ? run + 1 : 1;
                if (run > OW * 2 / 5 && toRaw(row[x]) > sea && toRaw(row[x]) - sea < (max - sea) / 20) fill.add(row[x]);
            }
        }
    }

    private int toRaw(short s) { return signed ? s : s & 0xFFFF; }

    private float toMeters(short s) {
        if (fill.contains(s)) return -1000;
        if (signed) return s;
        int v = s & 0xFFFF;
        if (v > sea) return (v - sea) * 8848f / Math.max(1, max - sea);
        if (flatOcean) return -1000;
        return -(sea - v) * 10994f / Math.max(1, sea - min);
    }

    /** Full-resolution sample. x wraps around the globe, y stops at the poles. */
    public float get(int x, int y) {
        x = Math.floorMod(x, width);
        y = Math.max(0, Math.min(height - 1, y));
        int tx = x / TILE, ty = y / TILE, key = ty * 100000 + tx;
        short[] tile = tiles.get(key);
        if (tile == null) {
            if (tiles.size() > 200) tiles.clear();
            tile = tiles.computeIfAbsent(key, k -> {
                try {
                    short[] t = new short[TILE * TILE];
                    ByteBuffer.wrap(Files.readAllBytes(cache.resolve(tx + "_" + ty + ".bin"))).asShortBuffer().get(t);
                    return t;
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
        }
        return toMeters(tile[(y % TILE) * TILE + x % TILE]);
    }

    /** Low-resolution sample for the world map and climate. u and v run 0..1 across the globe. */
    public float overview(double u, double v) {
        int x = Math.floorMod((int) Math.floor(u * OW), OW), y = Math.max(0, Math.min(OH - 1, (int) (v * OH)));
        return toMeters(overview[y * OW + x]);
    }
}
