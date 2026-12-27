package com.terra.mod;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import javax.imageio.ImageIO;

/**
 * Real nearby stars and their planets, plus a surface for each. Plain Java.
 * Orbits and masses come from published data; what surfaces LOOK like is an artist's guess.
 */
public final class Universe {
    public enum Kind { STAR, EARTH, ROCK, LAVA, MARS, VENUS, ICE, TEMPERATE, GAS, ICE_GIANT }
    public enum Mat { AIR, STONE, DEEPSLATE, BASALT, BLACKSTONE, MAGMA, RED_SAND, RED_STONE, SAND, SANDSTONE, GRAVEL, ANDESITE,
                      SNOW, PACKED_ICE, BLUE_ICE, WATER, GRASS, FOREST, CALCITE, TUFF, TERRACOTTA, BROWN, ORANGE, WHITE,
                      LIGHT_BLUE, BLUE, CYAN, GLOW_RED, GLOW_ORANGE, GLOW_YELLOW, GLOW_WHITE, GLASS }

    public record Star(String name, double ly, double ra, double dec, String type) {}
    /** gravity is relative to Earth; status is "confirmed", "candidate" or "star". */
    public record Body(int star, String name, Kind kind, double gravity, String status, String note) {}

    public static final int HALF = 2000, SPACING = 100_000, SEA = 63;
    public static final List<Star> STARS = new ArrayList<>();
    public static final List<Body> BODIES = new ArrayList<>();

    /** ra in hours, dec in degrees. planets: name,KIND,gravity,c(onfirmed)/?(candidate),note */
    private static void star(String name, double ly, double ra, double dec, String type, String... planets) {
        int s = STARS.size();
        STARS.add(new Star(name, ly, ra, dec, type));
        BODIES.add(new Body(s, name, Kind.STAR, 1, "star", type + " star, " + ly + " light years"));
        for (String p : planets) {
            String[] f = p.split("\\|");
            BODIES.add(new Body(s, f[0], Kind.valueOf(f[1]), Double.parseDouble(f[2]),
                    f[3].equals("c") ? "confirmed" : "candidate", f[4]));
        }
    }

    static {
        star("Sun", 0, 0, 0, "G2V",
            "Mercury|ROCK|0.38|c|Cratered bare rock", "Venus|VENUS|0.9|c|Volcanic plains under thick acid cloud",
            "Earth|EARTH|1|c|Home", "Moon|ROCK|0.17|c|Grey highlands and dark lava plains",
            "Mars|MARS|0.38|c|Cold red desert with polar ice", "Jupiter|GAS|2.53|c|Gas giant: you stand above the clouds",
            "Saturn|GAS|1.07|c|Ringed gas giant", "Uranus|ICE_GIANT|0.89|c|Ice giant", "Neptune|ICE_GIANT|1.14|c|Windy ice giant");
        star("Proxima Centauri", 4.25, 14.495, -62.68, "M5.5", "Proxima b|TEMPERATE|1.1|c|Habitable zone, hit by flares. Surface unknown",
            "Proxima c|ICE|1.8|?|Cold, doubtful candidate", "Proxima d|ROCK|0.5|?|Small hot world");
        star("Alpha Centauri A", 4.34, 14.66, -60.83, "G2V", "Alpha Cen A candidate|GAS|1.0|?|Possible giant seen by imaging");
        star("Alpha Centauri B", 4.34, 14.66, -60.84, "K1V");
        star("Barnard's Star", 5.96, 17.963, 4.69, "M4", "Barnard b|ROCK|0.6|c|Small, too hot for water",
            "Barnard c|ROCK|0.6|c|Small rocky world", "Barnard d|ROCK|0.55|c|Small rocky world", "Barnard e|ROCK|0.5|c|Small rocky world");
        star("Wolf 359", 7.86, 10.94, 7.01, "M6", "Wolf 359 candidate|ICE_GIANT|1.3|?|Unconfirmed");
        star("Lalande 21185", 8.3, 11.056, 35.97, "M2", "Lalande b|LAVA|1.4|c|Hot super-Earth", "Lalande c|ICE_GIANT|1.6|c|Cold and massive");
        star("Sirius A", 8.71, 6.752, -16.72, "A1");
        star("Sirius B", 8.71, 6.753, -16.73, "white dwarf");
        star("BL Ceti", 8.72, 1.650, -17.95, "M5.5", "BL Ceti candidate|ICE_GIANT|1.3|?|Unconfirmed");
        star("UV Ceti", 8.72, 1.652, -17.96, "M6");
        star("Ross 154", 9.71, 18.830, -23.84, "M3.5");
        star("Ross 248", 10.31, 23.699, 44.18, "M5.5");
        star("Epsilon Eridani", 10.47, 3.549, -9.46, "K2", "AEgir|GAS|2.0|c|Jupiter-like giant", "Epsilon Eri c|ICE_GIANT|1.1|?|Unconfirmed");
        star("Lacaille 9352", 10.72, 23.098, -35.85, "M0.5", "GJ 887 b|LAVA|1.7|c|Hot rocky or mini-Neptune",
            "GJ 887 c|LAVA|2.0|c|Warm super-Earth", "GJ 887 d|TEMPERATE|1.9|?|Habitable zone candidate");
        star("Ross 128", 11.01, 11.796, 0.80, "M4", "Ross 128 b|TEMPERATE|1.1|c|Temperate, quiet star. Surface unknown");
        star("EZ Aquarii A", 11.11, 22.643, -15.30, "M5");
        star("EZ Aquarii B", 11.11, 22.645, -15.31, "M");
        star("EZ Aquarii C", 11.11, 22.647, -15.29, "M");
        star("Procyon A", 11.4, 7.655, 5.22, "F5");
        star("Procyon B", 11.4, 7.656, 5.21, "white dwarf");
        star("61 Cygni A", 11.4, 21.115, 38.75, "K5");
        star("61 Cygni B", 11.4, 21.116, 38.74, "K7");
        star("Struve 2398 A", 11.49, 18.713, 59.63, "M3");
        star("Struve 2398 B", 11.49, 18.714, 59.62, "M3.5", "GJ 725 B b|ROCK|1.2|?|Candidate", "GJ 725 B c|ROCK|1.2|?|Candidate");
        star("Groombridge 34 A", 11.62, 0.306, 44.02, "M1.5", "GJ 15 A b|LAVA|1.3|c|Hot super-Earth", "GJ 15 A c|ICE_GIANT|2.0|c|Distant cold planet");
        star("Groombridge 34 B", 11.62, 0.308, 44.01, "M3.5");
        star("DX Cancri", 11.68, 8.497, 26.78, "M6.5");
        star("Epsilon Indi A", 11.87, 22.056, -56.79, "K5", "Epsilon Indi Ab|GAS|3.0|c|Very cold giant imaged by Webb");
        star("Tau Ceti", 11.91, 1.734, -15.94, "G8.5", "Tau Ceti g|LAVA|1.3|?|Hot", "Tau Ceti h|LAVA|1.3|?|Warm",
            "Tau Ceti e|VENUS|1.9|?|Probably too hot: Venus-like", "Tau Ceti f|TEMPERATE|1.9|?|Outer habitable zone candidate");
        star("GJ 1061", 11.98, 3.600, -44.51, "M5.5", "GJ 1061 b|ROCK|1.15|c|Hot rock", "GJ 1061 c|TEMPERATE|1.3|c|Habitable zone, surface unknown",
            "GJ 1061 d|TEMPERATE|1.25|c|Habitable zone, surface unknown");
        star("YZ Ceti", 12.12, 1.209, -17.00, "M4.5", "YZ Ceti b|LAVA|0.85|c|Scorched", "YZ Ceti c|LAVA|1.05|c|Hot", "YZ Ceti d|ROCK|1.05|c|Warm rock");
        star("Luyten's Star", 12.35, 7.457, 5.23, "M3.5", "Luyten b|TEMPERATE|1.6|c|Habitable zone super-Earth", "Luyten c|ROCK|1.1|c|Hot rock");
        star("Teegarden's Star", 12.5, 2.884, 16.88, "M6.5", "Teegarden b|TEMPERATE|1.05|c|Very Earth-like mass, surface unknown",
            "Teegarden c|ICE|1.05|c|Cool rocky world", "Teegarden d|ICE|0.9|c|Cold");
        star("Kapteyn's Star", 12.83, 5.195, -45.02, "M1.5");
        star("Lacaille 8760", 12.95, 21.288, -38.87, "M0");
        // the two extras
        star("TRAPPIST-1", 40.7, 23.108, -5.04, "M8", "TRAPPIST-1 b|ROCK|1.1|c|Webb: bare rock, no thick air",
            "TRAPPIST-1 c|ROCK|1.09|c|Webb: no thick air", "TRAPPIST-1 d|ROCK|0.62|c|No thick hydrogen air; still studied",
            "TRAPPIST-1 e|TEMPERATE|0.82|c|May or may not have air. Best water hope", "TRAPPIST-1 f|ICE|0.95|c|Likely icy",
            "TRAPPIST-1 g|ICE|1.04|c|Likely icy", "TRAPPIST-1 h|ICE|0.57|c|Frozen");
        star("Tabby's Star", 1470, 20.104, 44.46, "F3"); // odd dimming, thought to be dust; no confirmed planets
    }

    /** Which body owns this block, or -1 for empty space. */
    public static int bodyAt(int x, int z) {
        int i = Math.floorDiv(x + SPACING / 2, SPACING);
        return i < 0 || i >= BODIES.size() || Math.abs(x - i * SPACING) >= HALF || Math.abs(z) >= HALF ? -1 : i;
    }

    public static boolean solid(Body b) { return b.kind != Kind.STAR && b.kind != Kind.GAS && b.kind != Kind.ICE_GIANT; }

    public record Column(int top, Mat surface, Mat under, int waterTo) {}

    // ---- your own planet maps: config/terra/textures/<name>.png or .jpg ----

    private static java.nio.file.Path textureDir;
    private static final Map<Integer, Optional<BufferedImage>> TEXTURES = new ConcurrentHashMap<>();
    private static final Map<Integer, int[]> MAPS = new ConcurrentHashMap<>();
    

    public static void setTextureDir(java.nio.file.Path dir) { textureDir = dir; reload(); }
    public static void reload() { TEXTURES.clear(); CLOUDS.clear(); MAPS.clear(); CLOUD_MAPS.clear(); EXTRA.clear(); }

    private static final Map<Integer, Optional<BufferedImage>> CLOUDS = new ConcurrentHashMap<>();
    private static final Map<Integer, int[]> CLOUD_MAPS = new ConcurrentHashMap<>();

    /** "TRAPPIST-1 e" becomes "trappist-1_e". */
    public static String fileName(Body b) {
        return b.name.toLowerCase(Locale.ROOT).replace("'", "").replace(' ', '_');
    }

    private static BufferedImage texture(int index) {
        return TEXTURES.computeIfAbsent(index, i -> read(fileName(BODIES.get(i)))).orElse(null);
    }

    private static Optional<BufferedImage> read(String name) {
        for (String ext : new String[]{".png", ".jpg", ".jpeg"}) {
            try {
                java.io.File file = textureDir == null ? null : textureDir.resolve(name + ext).toFile();
                if (file != null && file.isFile()) return Optional.ofNullable(ImageIO.read(file));
            } catch (IOException | OutOfMemoryError e) {
                System.out.println("[Terra] could not read " + name + ext + ": " + e);
            }
        }
        for (String ext : new String[]{".png", ".jpg"}) {
            try (java.io.InputStream in = Universe.class.getResourceAsStream("/textures/" + name + ext)) {
                if (in != null) return Optional.ofNullable(ImageIO.read(in));
            } catch (IOException e) {
                System.out.println("[Terra] could not read built-in " + name + ext + ": " + e);
            }
        }
        return Optional.empty();
    }

    /** Height maps and the Earth land mask, by name. */
    private static final Map<String, Optional<BufferedImage>> EXTRA = new ConcurrentHashMap<>();

    /** Grey level 0..255 of an extra map, smoothed between pixels, or -1 if there is none. */
    private static double grey(String name, double u, double v) {
        BufferedImage img = EXTRA.computeIfAbsent(name, Universe::read).orElse(null);
        if (img == null) return -1;
        double gx = u * img.getWidth() - 0.5, gy = Math.max(0, Math.min(img.getHeight() - 1.001, v * img.getHeight() - 0.5));
        int x = (int) Math.floor(gx), y = (int) gy;
        double tx = gx - x, ty = gy - y;
        int w = img.getWidth(), a = Math.floorMod(x, w), b = Math.floorMod(x + 1, w);
        var r = img.getRaster();
        return (r.getSample(a, y, 0) * (1 - tx) + r.getSample(b, y, 0) * tx) * (1 - ty)
                + (r.getSample(a, y + 1, 0) * (1 - tx) + r.getSample(b, y + 1, 0) * tx) * ty;
    }

    /** Cloud cover 0..255 for each map pixel: from <name>_clouds.png, or made up for Earth and Mars. */
    private static int[] cloudMap(int index) {
        return CLOUD_MAPS.computeIfAbsent(index, i -> {
            Body body = BODIES.get(i);
            BufferedImage img = CLOUDS.computeIfAbsent(i, k -> read(fileName(body) + "_clouds")).orElse(null);
            int MW = img != null ? 1024 : 512, MH = MW / 2;
            int[] map = new int[MW * MH];
            for (int y = 0; y < MH; y++) for (int x = 0; x < MW; x++) {
                double amount = 0;
                if (img != null) { // brightness is the cloud; see-through pixels are clear sky
                    int px = (int) ((x + 0.5) / MW * img.getWidth()), py = (int) ((y + 0.5) / MH * img.getHeight());
                    int argb = img.getRGB(px, py);
                    amount = img.getColorModel().hasAlpha() ? (argb >>> 24) / 255.0 // Blender-style: alpha is the cloud
                            : ((argb >> 16 & 255) + (argb >> 8 & 255) + (argb & 255)) / 765.0;
                } else if (body.kind == Kind.EARTH || body.kind == Kind.MARS || body.kind == Kind.TEMPERATE) {
                    // bend the noise by more noise so clouds swirl instead of forming blobs
                    double wx = x + 45 * PlanetSim.fbm(i * 7L + 1, x, y, 64), wy = y + 25 * PlanetSim.fbm(i * 7L + 2, x, y, 64);
                    double cover = PlanetSim.fbm(i * 7L + 3, wx, wy * 2.2, 64), wisps = PlanetSim.fbm(i * 7L + 4, wx, wy * 3, 16);
                    amount = Math.max(0, cover * 1.3 + wisps * 0.6 - (body.kind == Kind.MARS ? 0.45 : 0.05));
                    if (body.kind == Kind.MARS) amount *= 0.5;
                }
                map[y * MW + x] = (int) (Math.max(0, Math.min(1, amount)) * 255);
            }
            return map;
        });
    }

    private static int sample(BufferedImage img, double u, double v) {
        int x = Math.floorMod((int) (u * img.getWidth()), img.getWidth());
        int y = Math.max(0, Math.min(img.getHeight() - 1, (int) (v * img.getHeight())));
        return img.getRGB(x, y) & 0xFFFFFF;
    }

    private static final Mat[] PAINTABLE = {Mat.STONE, Mat.DEEPSLATE, Mat.BASALT, Mat.BLACKSTONE, Mat.RED_SAND, Mat.RED_STONE,
            Mat.SAND, Mat.SANDSTONE, Mat.GRAVEL, Mat.ANDESITE, Mat.SNOW, Mat.PACKED_ICE, Mat.BLUE_ICE, Mat.GRASS, Mat.FOREST,
            Mat.CALCITE, Mat.TUFF, Mat.TERRACOTTA, Mat.BROWN, Mat.ORANGE, Mat.WHITE, Mat.LIGHT_BLUE, Mat.BLUE, Mat.CYAN};

    private static Mat nearest(int color) {
        Mat best = Mat.STONE;
        int score = Integer.MAX_VALUE;
        for (Mat m : PAINTABLE) {
            int c = rgb(m), r = (c >> 16 & 255) - (color >> 16 & 255), g = (c >> 8 & 255) - (color >> 8 & 255), b = (c & 255) - (color & 255);
            if (r * r + g * g + b * b < score) { score = r * r + g * g + b * b; best = m; }
        }
        return best;
    }

    /** x and z are blocks from the middle of the body's area. A texture, if present, colors the ground. */
    public static Column column(int index, int x, int z) {
        Column c = natural(index, x, z);
        Body body = BODIES.get(index);
        BufferedImage img = texture(index);
        if (body.kind == Kind.STAR) return c;
        double u = (x + HALF) / (2.0 * HALF), v = (z + HALF) / (2.0 * HALF);
        int top = c.top, water = c.waterTo;
        double bump = grey(fileName(body) + "_height", u, v);
        if (bump >= 0) top = SEA - 30 + (int) Math.round(bump * 0.65 + PlanetSim.fbm(index, x + HALF, z + HALF, 32) * 2);
        double mask = body.kind == Kind.EARTH ? grey("earth_land", u, v) : -1;
        boolean sea = mask >= 0 && Math.abs(mask - 92) < 7; // the mask's ocean is one flat grey
        if (mask >= 0) {
            top = sea ? SEA - 40 : SEA + 3 + (int) Math.max(0, PlanetSim.fbm(index * 31L + 5, x + HALF, z + HALF, 256) * 40);
            water = sea ? SEA : 0;
        }
        Mat paint = img == null ? c.surface : sea ? Mat.GRAVEL : nearest(sample(img, u, v));
        return new Column(top, paint, c.under, water);
    }

    private static Column natural(int index, int x, int z) {
        Body b = BODIES.get(index);
        double px = x + HALF, pz = z + HALF, seed = index * 1013;
        double hills = PlanetSim.fbm(index * 31L + 5, px, pz, 256), fine = PlanetSim.fbm(index * 31L + 9, px, pz, 32);
        return switch (b.kind) {
            case STAR -> {
                Mat glow = b.note.startsWith("M") ? Mat.GLOW_RED : b.note.startsWith("K") ? Mat.GLOW_ORANGE
                        : b.note.startsWith("G") ? Mat.GLOW_YELLOW : Mat.GLOW_WHITE;
                yield new Column(SEA + (int) (fine * 6), fine > 0.25 ? Mat.GLOW_YELLOW : glow, glow, 0);
            }
            case GAS, ICE_GIANT -> {
                int band = Math.floorMod((int) Math.floor((pz + 90 * hills + 30 * fine) / 130), 4);
                Mat[] gas = {Mat.TERRACOTTA, Mat.WHITE, Mat.ORANGE, Mat.BROWN}, ice = {Mat.LIGHT_BLUE, Mat.CYAN, Mat.LIGHT_BLUE, Mat.BLUE};
                Mat m = (b.kind == Kind.GAS ? gas : ice)[band];
                yield new Column(SEA + (int) (fine * 4), m, m, 0);
            }
            case EARTH -> {
                double u = px / (2.0 * HALF), v = pz / (2.0 * HALF);
                EarthColors.Cover c = EarthColors.cover(u, v);
                if (c == EarthColors.Cover.OCEAN) yield new Column(SEA - 40, Mat.GRAVEL, Mat.STONE, SEA);
                Mat m = c == EarthColors.Cover.ICE ? Mat.SNOW : c == EarthColors.Cover.DESERT ? Mat.SAND
                        : c == EarthColors.Cover.FOREST ? Mat.FOREST : Mat.GRASS;
                yield new Column(SEA + 3 + (int) Math.max(0, hills * 40 + fine * 6), m, Mat.STONE, 0);
            }
            case TEMPERATE -> { // one possible look: seas, dark bare land, an ice cap away from the middle
                int top = SEA + (int) (hills * 55 + fine * 8);
                if (top < SEA) yield new Column(top, Mat.GRAVEL, Mat.STONE, SEA);
                Mat m = Math.abs(z) > HALF * 0.75 + fine * 200 ? Mat.SNOW : fine > 0.1 ? Mat.TUFF : Mat.ANDESITE;
                yield new Column(top, m, Mat.STONE, 0);
            }
            case MARS -> new Column(SEA + (int) (hills * 40 + fine * 6 + crater(seed, px, pz)),
                    Math.abs(z) > HALF * 0.85 ? Mat.SNOW : fine > 0.15 ? Mat.RED_STONE : Mat.RED_SAND, Mat.RED_STONE, 0);
            case VENUS -> new Column(SEA + (int) (hills * 30 + fine * 5), fine > 0.3 ? Mat.MAGMA : hills > 0 ? Mat.SANDSTONE : Mat.BASALT, Mat.BASALT, 0);
            case LAVA -> {
                boolean crack = Math.abs(PlanetSim.fbm(index * 31L + 13, px, pz, 128)) < 0.04;
                yield new Column(SEA + (int) (hills * 30 + fine * 8) - (crack ? 4 : 0), crack ? Mat.MAGMA : Mat.BLACKSTONE, Mat.BASALT, 0);
            }
            case ICE -> new Column(SEA + (int) (hills * 25 + fine * 4 + crater(seed, px, pz) * 0.4),
                    Math.abs(PlanetSim.fbm(index * 31L + 13, px, pz, 128)) < 0.05 ? Mat.BLUE_ICE : fine > 0 ? Mat.SNOW : Mat.PACKED_ICE, Mat.PACKED_ICE, 0);
            case ROCK -> new Column(SEA + (int) (hills * 30 + fine * 6 + crater(seed, px, pz)),
                    fine > 0.2 ? Mat.ANDESITE : fine < -0.2 ? Mat.DEEPSLATE : Mat.GRAVEL, Mat.STONE, 0);
        };
    }

    /** Bowl-shaped craters with raised rims, a few sizes. */
    private static double crater(double seed, double x, double z) {
        double sum = 0;
        for (int cell = 700; cell >= 100; cell /= 3) {
            int cx = (int) Math.floor(x / cell), cz = (int) Math.floor(z / cell);
            for (int i = cx - 1; i <= cx + 1; i++) for (int j = cz - 1; j <= cz + 1; j++) {
                long h = ((long) (i * 73856093) ^ (long) (j * 19349663) ^ (long) seed * 83492791L ^ cell) * 0x9E3779B97F4A7C15L;
                double ox = (h >>> 48) / 65536.0, oz = (h >>> 32 & 0xFFFF) / 65536.0, r = cell * (0.1 + (h >>> 16 & 0xFFFF) / 65536.0 * 0.3);
                double d = Math.hypot(x - (i + ox) * cell, z - (j + oz) * cell) / r;
                if (d < 1) sum -= (1 - d * d) * r * 0.12;
                else if (d < 1.5) sum += (1.5 - d) * r * 0.05;
            }
        }
        return sum;
    }

    private static final int[] RGB = {0, 0x7d7d7d, 0x4d4d50, 0x55555a, 0x2c262c, 0xc8621e, 0xbe6621, 0x8f4a2f, 0xdbcfa3, 0xd8cb9b,
            0x857f7e, 0x888889, 0xf2f8f8, 0x8db4fa, 0x74a8fd, 0x2b52a0, 0x6f9f45, 0x35601f, 0xdfe0dc, 0x6c6d66, 0x985e43, 0x60321a,
            0xf07613, 0xe9ecec, 0x3aafd9, 0x35399d, 0x158991, 0xff5030, 0xff9a30, 0xffe060, 0xf4f6ff, 0xcfe8ee};
    public static int rgb(Mat m) { return RGB[m.ordinal()]; }

    // ---- globes for the star map ----

    /** The flat surface map of a body, made once and then reused: this is what keeps spinning fast. */
    private static int[] surfaceMap(int index) {
        return MAPS.computeIfAbsent(index, i -> {
            Body body = BODIES.get(i);
            BufferedImage img = texture(i);
            int MW = img != null ? 1024 : 512, MH = MW / 2;
            int[] map = new int[MW * MH];
            for (int y = 0; y < MH; y++) for (int x = 0; x < MW; x++) {
                double u = (x + 0.5) / MW, v = (y + 0.5) / MH;
                if (img != null) map[y * MW + x] = sample(img, u, v);
                else if (body.kind == Kind.EARTH) {
                    int c = EarthColors.rgb(u, v);
                    map[y * MW + x] = (c & 255) > (c >> 16) && (c & 255) < 110 ? mix(c, 0x1D3357, 0.8) : c;
                } else if (body.kind == Kind.MARS) {
                    double big = PlanetSim.fbm(i * 31L, x + 40 * PlanetSim.fbm(i * 31L + 1, x, y, 64), y, 64);
                    int c = mix(0xB07F58, 0x6E5A4C, big * 2.2);
                    c = mix(c, 0x000000, PlanetSim.fbm(i * 31L + 2, x, y, 16) * 0.2);
                    map[y * MW + x] = v < 0.06 || v > 0.93 ? 0xD8D4CE : c;
                }
                else if (body.kind == Kind.VENUS) { // from space you only see the cloud tops
                    double s = PlanetSim.fbm(i * 31L, x, y + 30 * PlanetSim.fbm(i * 31L + 1, x, y, 128), 64);
                    map[y * MW + x] = mix(0xD9B66F, 0xF3E2B0, 0.5 + s);
                } else {
                    Column c = natural(i, (int) ((u - 0.5) * 2 * HALF), (int) ((v - 0.5) * 2 * HALF));
                    int col = rgb(c.waterTo > c.top ? Mat.WATER : c.surface);
                    double grain = PlanetSim.fbm(i * 31L + 3, x, y, 32);
                    map[y * MW + x] = mix(col, grain > 0 ? 0xFFFFFF : 0x000000, Math.abs(grain) * 0.25);
                }
            }
            return map;
        });
    }

    /** Maps are always twice as wide as tall. */
    private static int lookup(int[] map, double u, double v) {
        int h = (int) Math.round(Math.sqrt(map.length / 2.0)), w = h * 2;
        return map[Math.min(h - 1, (int) (v * h)) * w + Math.min(w - 1, (int) (u * w))];
    }

    private static int mix(int a, int b, double t) { return MapColors.mix(a, b, t); }

    /** {color in the middle, color at the edge, haze in the middle, haze at the edge}, or null for airless. */
    private static double[] air(Body b) {
        return switch (b.kind) {
            case EARTH -> new double[]{0x3E587E, 0x7893B4, 0.42, 0.92};
            case MARS -> new double[]{0x6B5440, 0xA8896A, 0.22, 0.82};
            case VENUS -> new double[]{0xC8AC74, 0xE8D8A8, 0.30, 0.85};
            case TEMPERATE -> new double[]{0x44566E, 0x8098B0, 0.25, 0.75};
            case GAS -> new double[]{0x9A8468, 0xD8C4A0, 0.10, 0.70};
            case ICE_GIANT -> new double[]{0x3C7C9C, 0x98D0E4, 0.20, 0.75};
            default -> null;
        };
    }

    /**
     * A lit globe with atmosphere, clouds and rings as size x size ARGB. The planet's radius is 1/1.6 of the
     * half width, leaving room for the glow. spin turns it, 0..1 per rotation.
     */
    public static int[] globe(int index, int size, double spin) {
        Body b = BODIES.get(index);
        int[] map = surfaceMap(index), out = new int[size * size];
        boolean star = b.kind == Kind.STAR, rings = b.name.equals("Saturn");
        double[] air = air(b);
        int[] clouds = cloudMap(index);
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
            double nx = ((x + 0.5) / size * 2 - 1) * 1.6, ny = ((y + 0.5) / size * 2 - 1) * 1.6;
            double r = Math.sqrt(nx * nx + ny * ny);
            int color = 0;
            double alpha = 0;
            if (r <= 1) {
                double nz = Math.sqrt(1 - r * r);
                double u = Math.atan2(nx, nz) / (2 * Math.PI) + 0.5 + spin, v = Math.asin(ny) / Math.PI + 0.5;
                u -= Math.floor(u);
                color = lookup(map, u, v);
                double cu = u + spin * 0.15; // clouds drift over the ground
                cu -= Math.floor(cu);
                int cloud = lookup(clouds, cu, v);
                color = mix(color, b.kind == Kind.MARS ? 0xD8CFC6 : 0xF2F4F8, cloud / 255.0);
                if (star) color = mix(mix(color, 0x000000, (1 - nz) * 0.35), 0xFFFFFF, nz * 0.25);
                else {
                    double sun = -0.45 * nx - 0.22 * ny + 0.87 * nz; // sunlight from the upper left
                    double t = Math.max(0, Math.min(1, (sun + 0.12) / 0.8));
                    double light = t * t * (3 - 2 * t); // soft edge between day and night
                    if (air != null) {
                        double edge = Math.pow(1 - nz, 1.6);
                        color = mix(color, mix((int) air[0], (int) air[1], edge), air[2] + (air[3] - air[2]) * edge);
                    }
                    color = mix(0x010102, color, 0.02 + 0.98 * light);
                }
                alpha = 1;
            } else if (star) {
                color = mix(lookup(map, 0, 0.5), 0xFFFFFF, 0.2);
                alpha = Math.pow(Math.max(0, 1 - (r - 1) / 0.6), 2.5);
            } else if (air != null && r < 1.035) { // a thin, soft rim of air
                double sun = Math.max(0, Math.min(1, (-0.45 * nx - 0.22 * ny) / r + 0.5));
                color = (int) air[1];
                alpha = Math.pow(1 - (r - 1) / 0.035, 2) * sun * air[3];
            }
            // smooth the outline of the planet
            if (air == null && !star && r > 1 - 3.2 / size && r <= 1) alpha = (1 - r) * size / 3.2;
            if (rings) { // a tilted disc: in front of the planet below the middle, behind it above
                double rr = Math.hypot(nx, ny / 0.32);
                if (rr > 1.18 && rr < 1.58 && (r > 1 || ny > 0) && !(rr > 1.43 && rr < 1.47)) {
                    int ring = mix(0xCDB893, 0x8A7A60, 0.5 + 0.5 * Math.sin(rr * 90));
                    color = alpha > 0 ? mix(color, ring, 0.85) : ring;
                    alpha = Math.max(alpha, 0.85);
                }
            }
            out[y * size + x] = (int) (alpha * 255) << 24 | color;
        }
        return out;
    }
}
