package com.terra.mod;

/** Global climate on a coarse grid: heat, ocean currents, winds and moisture. Plain Java. */
public final class Climate {
    public static final int W = 512, H = 256;
    private final float[] temp = new float[W * H]; // sea-level temperature, C
    private final float[] rain = new float[W * H]; // 0 dry .. 1 wet
    private final double windSpeed;
    public final float[] ground = new float[W * H]; // meters

    public interface Elevation { float at(double u, double v); }

    public Climate(Elevation e) {
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++)
            ground[y * W + x] = e.at((x + 0.5) / W, (y + 0.5) / H);

        // more water means a milder, wetter planet; less water means hot, cold and dry extremes
        int sea = 0;
        for (float m : ground) if (m < 0) sea++;
        double water = sea / (double) (W * H) / 0.708; // 1 = as much ocean as Earth
        double contrast = 41 * Math.max(0.7, Math.min(1.5, 1.6 - 0.6 * water));
        double wetness = Math.max(0.4, Math.min(1.3, 0.3 + 0.7 * water));
        windSpeed = contrast / 41; // bigger temperature differences drive faster winds

        // temperature: latitude, then warm and cold ocean currents from the subtropical gyres
        float[] current = new float[W * H];
        for (int y = 0; y < H; y++) {
            double lat = latitude(y), a = Math.abs(lat);
            for (int x = 0; x < W; x++) {
                if (ground[y * W + x] >= 0) continue;
                double east = near(x, y, 1), west = near(x, y, -1); // 1 = coast right there
                double c = 0;
                if (a > 12 && a < 40) c = 5 * west - 6 * east;  // warm off east coasts, cold off west coasts
                else if (a >= 40 && a < 70) c = 7 * east - 4 * west; // gyres turn: now the reverse
                current[y * W + x] = (float) c;
            }
        }
        blur(current, 6);
        for (int y = 0; y < H; y++) {
            double s = Math.sin(Math.toRadians(latitude(y)));
            for (int x = 0; x < W; x++) temp[y * W + x] = (float) (28 - contrast * s * s) + current[y * W + x];
        }

        // moisture: walk the air downwind, picking it up over sea and raining it out over land
        for (int y = 0; y < H; y++) {
            double a = Math.abs(latitude(y));
            int wind = windDirection(latitude(y));
            // rising air makes rain, sinking air makes desert; blend smoothly between the zones
            double[][] zones = {{0, 1.7}, {10, 1.4}, {17, 0.8}, {25, 0.35}, {33, 0.55}, {45, 1.1}, {60, 1.1}, {90, 0.5}};
            int k = 1;
            while (a > zones[k][0]) k++;
            double belt = zones[k - 1][1] + (zones[k][1] - zones[k - 1][1]) * (a - zones[k - 1][0]) / (zones[k][0] - zones[k - 1][0]);
            double air = 0.6;
            for (int step = 0; step < W * 2; step++) {
                int x = Math.floorMod(wind * step, W), i = y * W + x;
                float m = ground[i];
                double drop;
                if (m < 0) {
                    air += (1 - air) * 0.08 * Math.max(0.2, (temp[i] + 5) / 30);
                    drop = air * 0.5;
                } else {
                    float before = ground[y * W + Math.floorMod(x - wind, W)];
                    double climb = Math.max(0, m - Math.max(0, before));
                    double lost = Math.min(air, air * (0.004 + climb / 4000));
                    drop = air * 0.8 + lost * 6;
                    air -= lost;
                    if (a < 12) air += (0.9 - air) * 0.08; // rainforests recycle their water
                }
                if (step >= W) rain[i] = (float) Math.max(0, Math.min(1, drop * belt * wetness));
            }
        }
        blur(rain, 7);
    }

    public static double latitude(int y) { return 90 - (y + 0.5) * 180.0 / H; }

    /** +1 = blows toward the east (westerlies), -1 = toward the west (trade and polar winds). */
    public static int windDirection(double lat) {
        double a = Math.abs(lat);
        return a > 30 && a < 60 ? 1 : -1;
    }

    private double near(int x, int y, int dir) {
        for (int i = 1; i <= 30; i++)
            if (ground[y * W + Math.floorMod(x + dir * i, W)] >= 0) return 1 - (i - 1) / 30.0;
        return 0;
    }

    private static void blur(float[] f, int r) {
        float[] t = new float[W * H];
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            float s = 0;
            for (int i = -r; i <= r; i++) s += f[y * W + Math.floorMod(x + i, W)];
            t[y * W + x] = s / (2 * r + 1);
        }
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            float s = 0;
            for (int i = -r; i <= r; i++) s += t[Math.max(0, Math.min(H - 1, y + i)) * W + x];
            f[y * W + x] = s / (2 * r + 1);
        }
    }

    private static double sample(float[] f, double u, double v) {
        double gx = u * W - 0.5, gy = Math.max(0, Math.min(H - 1.001, v * H - 0.5));
        int x = (int) Math.floor(gx), y = (int) gy;
        double tx = gx - x, ty = gy - y;
        int a = Math.floorMod(x, W), b = Math.floorMod(x + 1, W);
        return (f[y * W + a] * (1 - tx) + f[y * W + b] * tx) * (1 - ty)
                + (f[(y + 1) * W + a] * (1 - tx) + f[(y + 1) * W + b] * tx) * ty;
    }

    public double seaLevelTemp(double u, double v) { return sample(temp, u, wavy(u, v)); }
    public double rain(double u, double v) { return sample(rain, u, wavy(u, v)); }

    /** Bends climate zone borders so they aren't ruler-straight. */
    private static double wavy(double u, double v) {
        return v + 0.04 * PlanetSim.noise(91, u * PlanetSim.W, v * PlanetSim.H, 64)
                 + 0.015 * PlanetSim.noise(92, u * PlanetSim.W, v * PlanetSim.H, 16);
    }

    /** True if a rain cloud is over this point. Cloud systems drift with the local wind over time. */
    public boolean raining(long seed, double u, double v, double seconds) {
        double lat = 90 - v * 180;
        double x = u * PlanetSim.W - windDirection(lat) * seconds * windSpeed / 20.0, y = v * PlanetSim.H;
        double cloud = PlanetSim.noise(seed + 77, x, y, 16) + 0.5 * PlanetSim.noise(seed + 78, x, y, 8);
        return cloud > 0.75 - rain(u, v) * 0.9;
    }
}
