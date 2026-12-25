package com.terra.mod;

import java.util.Arrays;
import java.util.Random;

/** Plate tectonics on a W x H grid. East-west wraps. Plain Java, no Minecraft classes. */
public final class PlanetSim {
    public static final int W = 1024, H = 512, STEP_MY = 10;
    private static final int PLATES = 14, N = W * H;

    private static final class Plate { double vx, vy, ax, ay; int dx, dy; }

    /** Returns elevation in meters relative to sea level. */
    public static float[] run(long seed, int millionYears, int oceanPercent) {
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
            double qx = x + 90 * fbm(seed + 5, x, y, 256), qy = y + 90 * fbm(seed + 6, x, y, 256);
            double c = fbm(seed + 3, qx, qy, 256) + 0.25 * fbm(seed + 4, qx, qy, 64);
            elev[y * W + x] = c > 0.12 ? (float) (200 + 900 * (c - 0.12)) : -4000f;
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
        // each planet gets its own amount of water and depth of ocean basins
        Random water = new Random(seed ^ 0x5EA);
        double ocean = oceanPercent >= 0 ? oceanPercent / 100.0 : 0.5 + water.nextDouble() * 0.35;
        double depth = 0.65 + water.nextDouble() * 0.7;
        return finish(seed, elev, owner, plates, ocean, depth);
    }

    /** Turns the raw plate result into terrain: coasts, mountain chains, shelves, ridges and trenches. */
    private static float[] finish(long seed, float[] e, int[] owner, Plate[] plates, double ocean, double depth) {
        for (int i = 0; i < 3; i++) e = despeckle(e);

        // where plates meet: +1 = pushing together, -1 = pulling apart
        float[] push = new float[N], pull = new float[N];
        for (int y = 0; y < H - 1; y++) for (int x = 0; x < W; x++) {
            int i = y * W + x, a = owner[i];
            int[] next = {y * W + (x + 1) % W, i + W};
            for (int d = 0; d < 2; d++) {
                int b = owner[next[d]];
                if (a == b) continue;
                double closing = d == 0 ? plates[a].vx - plates[b].vx : plates[a].vy - plates[b].vy;
                if (closing > 0.3) push[i] = 1; else if (closing < -0.3) pull[i] = 1;
            }
        }
        float[] belt = spread(push, 9), rift = spread(pull, 5);

        float[] out = new float[N];
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            // bend everything by several sizes of noise so coasts and boundaries look ragged
            double wx = x + 28 * fbm(seed + 20, x, y, 64) + 5 * fbm(seed + 21, x, y, 16);
            double wy = y + 28 * fbm(seed + 30, x, y, 64) + 5 * fbm(seed + 31, x, y, 16);
            int at = Math.max(0, Math.min(H - 1, (int) Math.round(wy))) * W + Math.floorMod((int) Math.round(wx), W);
            float v = e[at] + (float) (260 * fbm(seed + 40, x, y, 32));
            if (v > 0) {
                double ridged = 1 - Math.abs(fbm(seed + 50, wx, wy, 32));
                double old = Math.max(0, fbm(seed + 51, x, y, 128));
                v += (float) (belt[at] * 9000 * ridged * ridged + old * 1500 * Math.pow(ridged, 4));
            }
            out[y * W + x] = v;
        }
        matchEarth(out, ocean, depth);

        // the sea floor gets its features after the land/sea split is fixed
        float[] land = new float[N];
        for (int i = 0; i < N; i++) land[i] = out[i] > 0 ? 1 : 0;
        float[] near = spread(land, 9);
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            int i = y * W + x;
            if (out[i] > 0) continue;
            double v = out[i] + 500 * depth * fbm(seed + 60, x, y, 32);
            v += rift[i] * 5000;                              // mid-ocean ridge
            v -= belt[i] * 9000;                              // subduction trench
            double shelf = Math.min(1, near[i] * 4);          // shallow water around continents
            v = v * (1 - shelf) + -120 * shelf;
            out[i] = (float) Math.max(-10900, Math.min(-5, v));
        }
        return out;
    }

    /** Removes one-cell streaks and specks left by moving plates. */
    private static float[] despeckle(float[] e) {
        float[] out = e.clone(), n = new float[9];
        for (int y = 1; y < H - 1; y++) for (int x = 0; x < W; x++) {
            int k = 0;
            for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++)
                n[k++] = e[(y + dy) * W + Math.floorMod(x + dx, W)];
            Arrays.sort(n);
            out[y * W + x] = n[4];
        }
        return out;
    }

    /** Box blur used to widen thin lines into zones. */
    private static float[] spread(float[] f, int r) {
        float[] t = new float[N], out = new float[N];
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            float s = 0;
            for (int i = -r; i <= r; i++) s += f[y * W + Math.floorMod(x + i, W)];
            t[y * W + x] = s / (2 * r + 1);
        }
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            float s = 0;
            for (int i = -r; i <= r; i++) s += t[Math.max(0, Math.min(H - 1, y + i)) * W + x];
            out[y * W + x] = s / (2 * r + 1);
        }
        return out;
    }

    /** Several octaves of noise, roughly in [-1, 1]. */
    public static double fbm(long seed, double x, double y, int scale) {
        double sum = 0, amp = 0.6;
        for (int s = scale; s >= 4; s /= 2, amp *= 0.55) sum += amp * noise(seed + s, x, y, s);
        return sum;
    }

    /** Keeps the shapes but gives heights Earth's spread: 29.2% land, highest 8849 m, trenches to -10900 m. */
    private static void matchEarth(float[] e, double oceanShare, double depth) {
        float[] sorted = e.clone();
        Arrays.sort(sorted);
        int ocean = (int) (N * oceanShare);
        double[][] sea = {{0, -10900}, {0.02, -6000}, {0.35, -4700}, {0.65, -3900}, {0.85, -2500}, {0.92, -150}, {1, -1}};
        double[][] land = {{0, 1}, {0.29, 200}, {0.56, 500}, {0.75, 1000}, {0.92, 2000}, {0.98, 4000}, {1, 8849}};
        for (int i = 0; i < N; i++) {
            int rank = Arrays.binarySearch(sorted, e[i]);
            e[i] = rank < ocean ? (float) Math.max(-10900, depth * curve(sea, rank / (double) ocean)) : curve(land, (rank - ocean) / (double) (N - 1 - ocean));
        }
    }

    private static float curve(double[][] c, double q) {
        int i = 1;
        while (i < c.length - 1 && q > c[i][0]) i++;
        double t = (q - c[i - 1][0]) / (c[i][0] - c[i - 1][0]);
        return (float) (c[i - 1][1] + (c[i][1] - c[i - 1][1]) * t);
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
