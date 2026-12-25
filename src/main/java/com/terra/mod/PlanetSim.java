package com.terra.mod;

import java.util.Arrays;
import java.util.Random;

/** Plate tectonics on a W x H grid. East-west wraps. Plain Java, no Minecraft classes. */
public final class PlanetSim {
    public static final int W = 1024, H = 512, STEP_MY = 10;
    private static final int PLATES = 14, N = W * H;

    private static final class Plate { double vx, vy, ax, ay; int dx, dy; }

    /** Returns elevation in meters relative to sea level. */
    public static float[] run(long seed, int millionYears) {
        Random r = new Random(seed);
        Plate[] plates = new Plate[PLATES];
        for (int i = 0; i < PLATES; i++) plates[i] = randomPlate(r);
        int[] sx = new int[PLATES], sy = new int[PLATES];
        for (int i = 0; i < PLATES; i++) { sx[i] = r.nextInt(W); sy[i] = r.nextInt(H); }

        int[] owner = new int[N];
        float[] elev = new float[N];
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            double wx = x + 60 * noise(seed + 1, x, y, 128), wy = y + 60 * noise(seed + 2, x, y, 128);
            int best = 0; double bd = Double.MAX_VALUE;
            for (int i = 0; i < PLATES; i++) {
                double dx = Math.abs(wx - sx[i]); dx = Math.min(dx, W - dx);
                double d = dx * dx + (wy - sy[i]) * (wy - sy[i]);
                if (d < bd) { bd = d; best = i; }
            }
            owner[y * W + x] = best;
            double c = noise(seed + 3, x, y, 256) + 0.5 * noise(seed + 4, x, y, 64);
            elev[y * W + x] = c > 0.15 ? (float) (200 + 900 * (c - 0.15)) : -4000f;
        }

        int steps = Math.max(1, millionYears / STEP_MY);
        for (int s = 0; s < steps; s++) {
            for (Plate p : plates) {
                p.ax += p.vx; p.ay += p.vy;
                p.dx = (int) p.ax; p.dy = (int) p.ay;
                p.ax -= p.dx; p.ay -= p.dy;
            }
            int[] no = new int[N]; Arrays.fill(no, -1);
            float[] ne = new float[N];
            int[][] crash = new int[PLATES][PLATES];
            for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
                int i = y * W + x, p = owner[i];
                int ty = y + plates[p].dy;
                if (ty < 0 || ty >= H) continue;
                int t = ty * W + Math.floorMod(x + plates[p].dx, W);
                if (no[t] < 0) { no[t] = p; ne[t] = elev[i]; continue; }
                float a = ne[t], b = elev[i];
                float hi = Math.max(a, b);
                if (a > 0 && b > 0) {            // continent meets continent: mountain belt
                    hi += 0.35f * Math.min(a, b) + 250;
                    crash[no[t]][p]++;
                } else if (hi > -1000) {         // ocean subducts: coastal range and volcanoes
                    hi += r.nextInt(40) == 0 ? 900 : 180;
                }
                if (b > a) no[t] = p;
                ne[t] = Math.min(hi, 8800);
            }
            // gaps left by drifting plates become new ocean floor at a mid-ocean ridge
            int[] gap = new int[N]; int n = 0;
            for (int i = 0; i < N; i++) if (no[i] < 0) gap[n++] = i;
            for (int i = 0; i < n; i++) { no[gap[i]] = owner[gap[i]]; ne[gap[i]] = -2600; }
            owner = no;
            elev = erode(ne);
            keepLandFraction(elev);

            // merge plates that have collided heavily
            for (int a = 0; a < PLATES; a++) for (int b = 0; b < PLATES; b++)
                if (a != b && crash[a][b] > 600) {
                    plates[a].vx = plates[b].vx = (plates[a].vx + plates[b].vx) / 2;
                    plates[a].vy = plates[b].vy = (plates[a].vy + plates[b].vy) / 2;
                }
            // every 200 million years a random plate rifts in two
            if (s % (200 / STEP_MY) == (200 / STEP_MY) - 1) split(owner, plates, r);
        }
        return finish(seed, elev);
    }

    /** Roughens coastlines and adds hills and ranges so continents don't look smooth and flat. */
    private static float[] finish(long seed, float[] e) {
        float[] out = new float[N];
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            double wx = x, wy = y, hills = 0;
            for (int scale = 64, i = 0; scale >= 8; scale /= 2, i++) {
                wx += scale * 0.4 * noise(seed + 20 + i, x, y, scale);
                wy += scale * 0.4 * noise(seed + 30 + i, x, y, scale);
                hills += noise(seed + 40 + i, x, y, scale) * scale / 64.0;
            }
            int sx = Math.floorMod((int) Math.round(wx), W), sy = Math.max(0, Math.min(H - 1, (int) Math.round(wy)));
            float v = e[sy * W + sx];
            if (v > 0) {
                double ridge = 1 - Math.abs(noise(seed + 50, wx, wy, 64));
                v += (float) Math.max(0, hills * 350 + Math.pow(ridge, 4) * 1800 * Math.max(0, noise(seed + 51, x, y, 128)));
            }
            out[y * W + x] = Math.min(8800, v);
        }
        return out;
    }

    /** Ocean water volume stays roughly constant, so sea level shifts to keep about 30% land. */
    private static void keepLandFraction(float[] e) {
        int[] hist = new int[2000]; // 10 m bins from -10000 to +10000
        for (float v : e) hist[Math.max(0, Math.min(1999, (int) ((v + 10000) / 10)))]++;
        int bin = 1999;
        for (int above = 0; bin > 0 && above + hist[bin] < N * 3 / 10; bin--) above += hist[bin];
        float level = bin * 10 - 10000 + 10;
        for (int i = 0; i < N; i++) e[i] = Math.min(8800, e[i] - level);
    }

    private static Plate randomPlate(Random r) {
        Plate p = new Plate();
        p.vx = r.nextDouble() * 6 - 3;
        p.vy = r.nextDouble() * 3 - 1.5;
        return p;
    }

    /** The smallest plate's id is freed (joins a neighbor) and reused for half of the largest. */
    private static void split(int[] owner, Plate[] plates, Random r) {
        int[] size = new int[PLATES];
        for (int o : owner) size[o]++;
        int big = 0, small = 0;
        for (int i = 1; i < PLATES; i++) {
            if (size[i] > size[big]) big = i;
            if (size[i] < size[small]) small = i;
        }
        if (big == small) return;
        long sumX = 0; int anchor = -1;
        for (int i = 0; i < N; i++) if (owner[i] == big) { anchor = i % W; break; }
        for (int i = 0; i < N; i++) if (owner[i] == big) sumX += Math.floorMod(i % W - anchor + W / 2, W) - W / 2;
        int mid = anchor + (int) (sumX / size[big]);
        for (int i = 0; i < N; i++) {
            if (owner[i] == small) owner[i] = big == 0 ? 1 : 0;
            else if (owner[i] == big && Math.floorMod(i % W - mid + W / 2, W) > W / 2) owner[i] = small;
        }
        plates[small] = randomPlate(r);
        plates[small].vx = Math.abs(plates[small].vx);
        plates[big].vx = -plates[small].vx;
    }

    private static float[] erode(float[] e) {
        float[] out = new float[N];
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            int i = y * W + x;
            float avg = (e[y * W + (x + 1) % W] + e[y * W + (x + W - 1) % W]
                    + e[Math.max(y - 1, 0) * W + x] + e[Math.min(y + 1, H - 1) * W + x]) / 4;
            float v = e[i] + (avg - e[i]) * 0.3f;
            if (v > 0) v *= 0.99f;                 // rivers and weather wear land down
            else if (v < -2000) v -= (v + 5000) * 0.04f; // old ocean floor cools and sinks
            out[i] = v;
        }
        return out;
    }

    /** Smooth value noise in [-1, 1] that wraps east-west when scale divides W. */
    public static double noise(long seed, double x, double y, int scale) {
        double fx = x / scale, fy = y / scale;
        int x0 = (int) Math.floor(fx), y0 = (int) Math.floor(fy), period = Math.max(1, W / scale);
        double tx = fx - x0, ty = fy - y0;
        tx = tx * tx * (3 - 2 * tx); ty = ty * ty * (3 - 2 * ty);
        double a = hash(seed, Math.floorMod(x0, period), y0), b = hash(seed, Math.floorMod(x0 + 1, period), y0);
        double c = hash(seed, Math.floorMod(x0, period), y0 + 1), d = hash(seed, Math.floorMod(x0 + 1, period), y0 + 1);
        return (a + (b - a) * tx) * (1 - ty) + (c + (d - c) * tx) * ty;
    }

    private static double hash(long seed, int x, int y) {
        long h = seed + x * 0x9E3779B97F4A7C15L + y * 0xC2B2AE3D27D4EB4FL;
        h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        h ^= h >>> 31;
        return (h >>> 11) * 0x1.0p-52 - 1;
    }
}
