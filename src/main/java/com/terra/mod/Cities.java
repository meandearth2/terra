package com.terra.mod;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntFunction;

/**
 * New York and Toronto's airports and three landmarks, at 1 block = 1 meter on real shorelines. Plain Java.
 */
public final class Cities {
    public enum Mat { GRASS, LEAVES, LOG, PAVEMENT, APRON, RUNWAY, PAINT, YELLOW, RED, WHITE, CONCRETE, STONE, GRANITE,
                      STEEL, GLASS, BLUE_GLASS, DARK_GLASS, COPPER, GOLD, LAMP,
                      GRAY, BLUE, ORANGE, GREEN }

    /** ground = block height of the surface (or water surface); body gives blocks 1..height above it. */
    public record Column(boolean water, int ground, Mat surface, int height, IntFunction<Mat> body) {}

    private record Airport(double lat, double lon, boolean terminal, double[][] runways) {} // {lat1, lon1, lat2, lon2, width}
    public record City(String name, double lat, double lon, double radius, int ground, Airport[] airports) {}
    /** Places you can jump to with /goto. */
    public record Site(String name, City city, double lat, double lon) {}

    public static final City[] ALL = {
        new City("newyork", 40.72, -73.91, 20000, 65, new Airport[]{
                new Airport(40.6440, -73.7822, true, new double[][]{
                    {40.622002, -73.785599, 40.650509, -73.763322, 61}, {40.625401, -73.770321, 40.645199, -73.754898, 61},
                    {40.657799, -73.790199, 40.643700, -73.759300, 61}, {40.648399, -73.816704, 40.627899, -73.771599, 61}}),
                new Airport(40.7735, -73.8720, true, new double[][]{
                    {40.769199, -73.884102, 40.785400, -73.870697, 46}, {40.782299, -73.878502, 40.772099, -73.857101, 46}})}),
        new City("toronto", 43.67, -79.45, 22000, 71, new Airport[]{
                new Airport(43.6275, -79.3962, false, new double[][]{
                    {43.625858, -79.397552, 43.630199, -79.390442, 46}, {43.627468, -79.403336, 43.630974, -79.389069, 46},
                    {43.629700, -79.400597, 43.623901, -79.393898, 46}})})
    };

    private static final City NY = ALL[0], TO = ALL[1];
    private static final double[] CN = {43.6426, -79.3871}, WTC = {40.7127, -74.0134}, LIBERTY = {40.6892, -74.0445};

    private static final double[] PEARSON = {43.6836, -79.6207};

    public static final Site[] SITES = { // viewpoints a short walk away from each thing
        new Site("cntower", TO, CN[0] - 0.0030, CN[1]), new Site("onewtc", NY, WTC[0] - 0.0030, WTC[1]),
        new Site("liberty", NY, LIBERTY[0] - 0.0013, LIBERTY[1]), new Site("pearson", TO, PEARSON[0] - 280 / 110950.0, PEARSON[1]),
        new Site("billybishop", TO, 43.6292, -79.3962), new Site("jfk", NY, 40.6405, -73.7822),
        new Site("laguardia", NY, 40.7715, -73.8720)
    };

    public static double east(City c, double lon) { return (lon - c.lon) * 111320 * Math.cos(Math.toRadians(c.lat)); }
    public static double north(City c, double lat) { return (lat - c.lat) * 110950; }

    // Around a city, one block is mpb meters in both directions, so shapes and angles stay true.
    private static double centerX(City c, double mpb) { return c.lon / 360 * 40_075_000 / mpb; }
    private static double centerZ(City c, double mpb) { return -c.lat / 360 * 40_075_000 / mpb; }

    public static int[] blockOf(Site s, double mpb) {
        return new int[]{(int) (centerX(s.city, mpb) + east(s.city, s.lon) / mpb),
                         (int) (centerZ(s.city, mpb) - north(s.city, s.lat) / mpb)};
    }

    /** The column at a block position, or null outside both cities. */
    public static Column at(int bx, int bz, double mpb) {
        for (City c : ALL) {
            double e = (bx - centerX(c, mpb)) * mpb, n = -(bz - centerZ(c, mpb)) * mpb;
            if (Math.abs(e) >= c.radius || Math.abs(n) >= c.radius || Math.hypot(e, n) >= c.radius) continue;
            return column(c, e, n, bx, bz);
        }
        return null;
    }

    private static Column column(City c, double e, double n, int bx, int bz) {
        if (c == TO) {
            double x = e - east(c, CN[1]), y = n - north(c, CN[0]);
            if (Math.hypot(x, y) < 40) return tall(c, Mat.PAVEMENT, 553, h -> cnTower(x, y, h));
        } else {
            double x = e - east(c, WTC[1]), y = n - north(c, WTC[0]);
            if (Math.max(Math.abs(x), Math.abs(y)) < 45) return tall(c, Mat.PAVEMENT, 541, h -> oneWtc(x, y, h));
            double lx = e - east(c, LIBERTY[1]), ly = n - north(c, LIBERTY[0]);
            if (Math.hypot(lx, ly) < 60) return tall(c, Mat.GRASS, 93, h -> liberty(lx, ly, h));
            if (Math.hypot(lx, ly) < 110) return flat(c, Math.hypot(lx, ly) < 66 ? Mat.PAVEMENT : Mat.GRASS);
        }
        if (c == TO) { // Pearson comes from a Blockbench model, centered on the real terminal position
            Column model = PearsonModel.at((int) Math.floor(e - east(c, PEARSON[1])),
                    (int) Math.floor(north(c, PEARSON[0]) - n) - 122, c.ground);
            if (model != null) return model;
        }
        if (water(c, e, n)) return new Column(true, c.ground - 2, null, 0, null);
        for (Airport a : c.airports) {
            Column col = airport(c, a, e, n);
            if (col != null) return col;
        }
        int dice = Math.floorMod(bx * 7919 + bz * 104729 + (bx * bz) * 31, 211);
        if (dice == 0) return tall(c, Mat.GRASS, 6, h -> h < 5 ? Mat.LOG : Mat.LEAVES);
        if (dice < 4) return tall(c, Mat.GRASS, 5, h -> h > 3 ? Mat.LEAVES : null);
        return flat(c, Mat.GRASS);
    }

    private static Column flat(City c, Mat surface) { return new Column(false, c.ground, surface, 0, null); }
    private static Column tall(City c, Mat surface, int height, IntFunction<Mat> body) {
        return new Column(false, c.ground, surface, height, body);
    }

    /** Land outlines rasterized once at 15 m per pixel. */
    private static final Map<String, BufferedImage> LAND = new ConcurrentHashMap<>();
    private static final double PIXEL = 15;

    private static BufferedImage rasterize(City c) {
        int size = (int) (c.radius * 2 / PIXEL) + 2;
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                Cities.class.getResourceAsStream("/" + c.name + "_land.txt"), StandardCharsets.UTF_8))) {
            for (String line = in.readLine(); line != null; line = in.readLine()) fill(g, c, line);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (c.name.equals("toronto")) { // the data stops at the city limits: fill in Mississauga and the north
            fill(g, c, "-79.9,43.45 -79.60,43.548 -79.543,43.586 -79.543,43.9 -79.9,43.9");
            fill(g, c, "-79.545,43.72 -79.0,43.79 -79.0,43.9 -79.545,43.9");
        }
        g.dispose();
        return img;
    }

    private static void fill(Graphics2D g, City c, String ring) {
        Path2D.Double path = new Path2D.Double();
        for (String pair : ring.split(" ")) {
            int comma = pair.indexOf(',');
            double x = (east(c, Double.parseDouble(pair.substring(0, comma))) + c.radius) / PIXEL;
            double y = (c.radius - north(c, Double.parseDouble(pair.substring(comma + 1)))) / PIXEL;
            if (path.getCurrentPoint() == null) path.moveTo(x, y); else path.lineTo(x, y);
        }
        path.closePath();
        g.fill(path);
    }

    private static boolean water(City c, double e, double n) {
        BufferedImage img = LAND.computeIfAbsent(c.name, k -> rasterize(c));
        int x = (int) ((e + c.radius) / PIXEL), y = (int) ((c.radius - n) / PIXEL);
        return img.getRaster().getSample(x, y, 0) == 0;
    }

    // ---- landmarks: x = meters east, y = meters north, h = meters up ----

    /** Three tapering concrete legs around a core, the main pod, the SkyPod and the antenna. */
    private static Mat cnTower(double x, double y, int h) {
        double r = Math.hypot(x, y);
        if (h >= 330 && h <= 360) { // main pod
            if (h < 336) return r < 12 + (h - 330) * 1.6 ? Mat.CONCRETE : null;
            if (h < 342) return r < 23 - Math.abs(h - 339) * 0.8 ? Mat.WHITE : null;       // donut-shaped radome
            if (h < 352) return r < 20 ? (r > 18 && h % 4 != 2 ? Mat.DARK_GLASS : h % 4 == 2 ? Mat.WHITE : r > 18 ? Mat.DARK_GLASS : null) : null;
            return r < 19 - (h - 352) * 1.2 ? Mat.CONCRETE : null;
        }
        if (h >= 444 && h <= 456) return r < (h < 447 || h > 453 ? 6 : 9) ? (h >= 447 && h <= 450 && r > 7 ? Mat.DARK_GLASS : Mat.WHITE) : null;
        if (h > 456) { // antenna mast
            if (r > (h < 500 ? 3.2 : h < 535 ? 2.0 : 0.8)) return null;
            return h > 550 ? Mat.LAMP : (h / 12) % 2 == 0 ? Mat.WHITE : Mat.RED;
        }
        if (h > 356) return r < 7.5 - (h - 356) * 0.015 ? Mat.CONCRETE : null;             // upper shaft
        double t = h / 330.0, core = 11 - 3 * t, reach = 9 + 27 * Math.pow(1 - t, 2.2), width = 5.5 - 2 * t;
        if (r < core) {
            if (h <= 5 && y < 0 && Math.abs(x) < 3) return null;                            // entrance
            return Mat.CONCRETE;
        }
        for (int leg = 0; leg < 3; leg++) {
            double a = Math.toRadians(90 + leg * 120);
            double along = x * Math.cos(a) + y * Math.sin(a), across = -x * Math.sin(a) + y * Math.cos(a);
            if (along > 0 && along < reach && Math.abs(across) < width / 2) {
                return along < core + 2 && Math.abs(across) < 1 ? Mat.GLASS : Mat.CONCRETE; // glass elevator strips
            }
        }
        return null;
    }

    /** Square base that turns into eight tall glass triangles, ending in a square rotated 45 degrees. */
    private static Mat oneWtc(double x, double y, int h) {
        double a = 30.5, r = Math.hypot(x, y);
        if (h > 417) {
            if (h <= 424 && r > 17 && r < 20) return h == 420 ? Mat.LAMP : Mat.STEEL;       // communication ring
            if (r > (h < 470 ? 2.6 : h < 520 ? 1.6 : 0.8)) return null;
            return h > 538 ? Mat.LAMP : h % 15 == 0 ? Mat.WHITE : Mat.STEEL;                // spire
        }
        double t = Math.max(0, (h - 57) / 360.0);
        double edge = Math.min(a - Math.max(Math.abs(x), Math.abs(y)),
                               (a * (2 - t) - Math.abs(x) - Math.abs(y)) / Math.sqrt(2));
        if (edge < 0) return null;
        if (h <= 8 && y < -a + 3 && Math.abs(x) < 4) return null;                           // entrance
        if (edge < 1.6) {
            if (h <= 57) return Math.floorMod((int) x + (int) y, 3) == 0 ? Mat.STEEL : Mat.GLASS; // finned podium
            if (h > 414) return Mat.STEEL;
            return Math.abs(x) + Math.abs(y) > a * (2 - t) - 2.5 && Math.max(Math.abs(x), Math.abs(y)) > a - 2.5 ? Mat.STEEL : h % 4 == 0 ? Mat.GLASS : Mat.BLUE_GLASS;
        }
        if (h % 8 == 0 || h == 417) return Mat.PAVEMENT;                                    // floors
        return r < 4 && h % 8 != 0 ? (r > 3 ? Mat.CONCRETE : null) : null;                  // central core
    }

    /** Eleven-point fort, granite pedestal, robed figure with crown, tablet and raised torch. */
    private static Mat liberty(double x, double y, int h) {
        double r = Math.hypot(x, y), angle = Math.atan2(y, x), box = Math.max(Math.abs(x), Math.abs(y));
        if (h <= 9) {
            double phase = Math.abs(((angle / (2 * Math.PI) * 11) % 1 + 1) % 1 - 0.5) * 2;  // 0..1 around each point
            double star = 34 + 20 * phase;
            return r < star ? (r > star - 2.5 || h == 9 ? Mat.STONE : h < 9 ? Mat.STONE : null) : null;
        }
        if (h <= 15) return box < 17 ? Mat.GRANITE : null;
        if (h <= 40) {
            double half = 11.5 - (h - 15) * 0.14;
            boolean column = h > 29 && h < 37 && box > half - 1.2 && ((int) Math.abs(Math.min(Math.abs(x), Math.abs(y)))) % 3 == 1;
            return box < half && !column ? Mat.GRANITE : null;
        }
        if (h <= 47) return box < (h <= 42 || h >= 46 ? 9.5 : 7.5) ? Mat.GRANITE : null;    // balcony and cap
        // the statue faces south here; h 48..82 is the body
        if (h <= 74) {
            double t = (h - 48) / 26.0, wide = 6.2 - 2.4 * t, deep = 5.2 - 2.4 * t;
            double fold = 0.5 * Math.sin(angle * 9 + h * 0.15);                             // drapery folds
            if (Math.hypot(x / wide, (y) / deep) < 1 + fold / wide) return Mat.COPPER;
        }
        if (h >= 66 && h <= 74 && x >= 3.5 && x <= 6.5 && y >= -4 && y <= -2) return Mat.COPPER; // tablet in left hand
        if (h > 74 && h <= 76) return r < 1.8 ? Mat.COPPER : null;                          // neck
        double head = Math.sqrt(x * x + y * y + (h - 79.0) * (h - 79.0));
        if (head < 3.2) return Mat.COPPER;
        if (h >= 81 && h <= 85 && y < 2) {                                                  // seven crown rays
            for (int ray = 0; ray < 7; ray++) {
                double a = Math.toRadians(180 + ray * 30), reach = 3 + (h - 81);
                if (Math.hypot(x - Math.cos(a) * reach, y + Math.sin(a) * -reach * 0.3) < 0.8) return Mat.COPPER;
            }
        }
        if (h >= 70 && h <= 88) { // raised right arm
            double t = (h - 70) / 18.0;
            if (Math.hypot(x - (-3.5 - 2.5 * t), y) < 1.5) return Mat.COPPER;
        }
        double torch = Math.hypot(x + 6, y);
        if (h == 89) return torch < 2.6 ? Mat.COPPER : null;                                // torch balcony
        if (h >= 90 && h <= 93) return torch < (h < 92 ? 1.6 : 0.9) ? (h == 91 ? Mat.LAMP : Mat.GOLD) : null;
        return null;
    }

    // ---- airports ----

    private static Column airport(City c, Airport a, double e, double n) {
        double tx = e - east(c, a.lon), ty = n - north(c, a.lat);
        Mat taxi = null;
        for (double[] r : a.runways) {
            double ax = east(c, r[1]), ay = north(c, r[0]), dx = east(c, r[3]) - ax, dy = north(c, r[2]) - ay;
            double length = Math.hypot(dx, dy);
            double along = ((e - ax) * dx + (n - ay) * dy) / length, across = ((e - ax) * dy - (n - ay) * dx) / length;
            double half = r[4] / 2, side = Math.abs(across), end = Math.min(along, length - along);
            if (end >= 0 && side <= half) return flat(c, runwayPaint(across, side, half, along, end));
            if (end >= 0 && side > half && side <= half + 1.5 && along % 60 < 1.5) return flat(c, Mat.LAMP);
            if (!a.terminal) continue;
            // parallel taxiway on the terminal side, joined at the ends and the middle
            double toward = Math.signum((east(c, a.lon) - ax) * dy - (north(c, a.lat) - ay) * dx);
            double off = across * toward - (half + 150);
            if (end >= 0 && Math.abs(off) <= 12) taxi = Math.abs(off) < 0.7 ? Mat.YELLOW : Mat.PAVEMENT;
            double mid = Math.min(Math.abs(along - length / 2), Math.min(Math.abs(along - 15), Math.abs(along - length + 15)));
            if (mid <= 12 && across * toward > half && off < 0) taxi = mid < 0.7 ? Mat.YELLOW : Mat.PAVEMENT;
        }
        Column building = terminal(c, a, tx, ty);
        if (building != null) return building;
        return taxi == null ? null : flat(c, taxi);
    }

    private static Mat runwayPaint(double across, double side, double half, double along, double end) {
        if (side > half - 2 && side <= half - 1) return Mat.PAINT;                           // edge lines
        if (end > 6 && end < 36 && side > 2 && side < half - 3 && Math.floorMod((int) side, 4) < 2) return Mat.PAINT; // threshold
        if (end > 300 && end < 345 && side > 6 && side < 14) return Mat.PAINT;               // aiming point
        if (end > 60 && across > -0.7 && across <= 0.7 && along % 50 < 30) return Mat.PAINT; // centerline
        return Mat.RUNWAY;
    }

    /** Big airports: glass terminal with two piers, parked airliners, apron and control tower. */
    private static Column terminal(City c, Airport a, double x, double y) {
        if (!a.terminal) { // a small hangar-style terminal
            double w = Math.abs(x), d = Math.abs(y - 330);
            return w < 40 && d < 12 ? hall(c, w > 39 || d > 11, 8) : null;
        }
        if (Math.abs(x) <= 150 && Math.abs(y) <= 35) return hall(c, Math.abs(x) > 148 || Math.abs(y) > 33, 20);
        for (int pier = -1; pier <= 1; pier += 2) {
            double w = Math.abs(x - pier * 110);
            if (w <= 15 && y > 35 && y <= 240) return hall(c, w > 13 || y > 238, 10);
        }
        double tower = Math.hypot(x - 280, y);
        if (tower < 9) return tall(c, Mat.PAVEMENT, 72, h -> {
            if (h < 60) return tower < 5 && tower > 3.5 ? Mat.CONCRETE : null;
            if (h == 60 || h >= 68 && h <= 69) return Mat.WHITE;
            if (h < 68) return tower > 7.5 ? Mat.DARK_GLASS : null;
            return tower < 0.8 ? (h == 72 ? Mat.LAMP : Mat.STEEL) : null;
        });
        for (int gate = 0; gate < 4; gate++) { // airliners nosed in toward the piers
            double px = x - (gate % 2 == 0 ? -1 : 1) * 47, py = y - (gate < 2 ? 100 : 185);
            if (Math.abs(px) < 22 && Math.abs(py) < 22) {
                double nose = gate % 2 == 0 ? -px : px; // +nose points at the pier
                if (plane(nose, py, 4) != null || plane(nose, py, 2) != null || plane(nose, py, 6) != null
                        || plane(nose, py, 10) != null)
                    return tall(c, Mat.APRON, 14, h -> plane(nose, py, h));
            }
        }
        return Math.abs(x) < 330 && y > -90 && y < 300 ? flat(c, Math.floorMod((int) x, 47) == 0 && y > 35 ? Mat.YELLOW : Mat.APRON) : null;
    }

    private static Column hall(City c, boolean wall, int height) {
        return tall(c, Mat.PAVEMENT, height, h -> h == height ? Mat.WHITE
                : !wall ? (h == 6 && height > 12 ? Mat.PAVEMENT : null) : h % 5 == 0 ? Mat.STEEL : Mat.BLUE_GLASS);
    }

    /** A 38 m airliner: f = meters toward the nose, s = sideways, h = up. */
    private static Mat plane(double f, double s, int h) {
        double side = Math.abs(s), body = Math.hypot(s, h - 5);
        if (f > -19 && f < 19 && body < (f > 13 ? 2.4 - (f - 13) * 0.3 : f < -12 ? 2.4 - (-12 - f) * 0.2 : 2.4))
            return h == 5 && body > 1.4 ? Mat.DARK_GLASS : Mat.WHITE;
        double sweep = 3 - side * 0.45;
        if (h == 4 && side < 18 && f < sweep + 3 && f > sweep - 3 + side * 0.12) return Mat.STEEL; // wings
        if ((h == 2 || h == 3) && Math.abs(side - 7) < 1.2 && f > -1 && f < 4) return Mat.CONCRETE; // engines
        if (h == 6 && side < 7 && f < -13 - side * 0.5 && f > -18 - side * 0.5) return Mat.STEEL;    // tailplane
        if (side < 0.7 && h > 6 && h <= 13 && f < -11 - (h - 6) * 0.8 && f > -19) return Mat.BLUE_GLASS; // fin
        if (h <= 2 && (side < 0.7 && Math.abs(f - 11) < 1 || Math.abs(side - 3) < 0.8 && Math.abs(f) < 1)) return Mat.RUNWAY; // wheels
        return null;
    }
}
