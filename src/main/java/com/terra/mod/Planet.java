package com.terra.mod;

import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraftforge.fml.loading.FMLPaths;

/** Block-space view of the planet: 64 blocks per grid cell, about 65 km x 33 km. */
public final class Planet {
    public static final int CELL = 64, SEA = 63, TOP = 1960;
    public static final double VERTICAL = 0.2; // blocks per meter of real elevation
    private static long seed;
    private static Planet realistic, gaia;
    public static boolean gaiaMissing;

    private final float[] elev;   // Realistic
    private final EarthData earth; // Gaia
    private final int w, h, cell;

    private Planet(float[] elev, EarthData earth, int w, int h, int cell) {
        this.elev = elev; this.earth = earth; this.w = w; this.h = h; this.cell = cell;
    }

    public static synchronized void reset(long s) { seed = s; realistic = gaia = null; gaiaMissing = false; }

    public static synchronized Planet get(boolean isGaia) {
        if (isGaia) {
            if (gaia == null) gaia = loadEarth();
            return gaia;
        }
        if (realistic == null) realistic = new Planet(PlanetSim.run(seed, TerraMod.MILLION_YEARS.get()), null,
                PlanetSim.W, PlanetSim.H, CELL);
        return realistic;
    }

    /** Looks in config/terra for an equirectangular heightmap. */
    private static Planet loadEarth() {
        Path dir = FMLPaths.CONFIGDIR.get().resolve("terra");
        try {
            for (String name : new String[]{"EARTH_DISPLACE_42K_16BITS.tif", "earth.tif", "earth.png"}) {
                Path f = dir.resolve(name);
                if (Files.exists(f)) {
                    EarthData d = new EarthData(f, dir.resolve("earth_cache"), TerraMod.SEA_VALUE.get());
                    return new Planet(null, d, d.width, d.height, TerraMod.GAIA_BLOCKS_PER_PIXEL.get());
                }
            }
        } catch (Throwable ex) {
            ex.printStackTrace();
        }
        gaiaMissing = true;
        float[] sea = new float[PlanetSim.W * PlanetSim.H];
        java.util.Arrays.fill(sea, -100f);
        return new Planet(sea, null, PlanetSim.W, PlanetSim.H, CELL);
    }

    private float sample(int x, int y) {
        if (earth != null) return earth.get(x, y);
        return elev[Math.max(0, Math.min(h - 1, y)) * w + Math.floorMod(x, w)];
    }

    public int widthBlocks() { return w * cell; }

    private double halfHeight() { return h * cell / 2.0; }

    /** Elevation in meters at a block position. 0,0 is the middle of the map. */
    public double meters(int bx, int bz) {
        double gx = bx / (double) cell + w / 2.0, gy = bz / (double) cell + h / 2.0;
        int x = (int) Math.floor(gx), y = (int) Math.floor(gy);
        double tx = gx - x, ty = gy - y;
        double m = (sample(x, y) * (1 - tx) + sample(x + 1, y) * tx) * (1 - ty)
                 + (sample(x, y + 1) * (1 - tx) + sample(x + 1, y + 1) * tx) * ty;
        double rough = earth != null ? (m > 0 ? 8 + m * 0.02 : 5) : 15 + Math.max(0, m) * 0.12;
        double nx = bx / 4.0, nz = bz / 4.0;
        return m + rough * (PlanetSim.noise(seed + 9, nx, nz, 8) + 0.4 * PlanetSim.noise(seed + 10, nx * 4, nz * 4, 8));
    }

    /** Cheap, coarse elevation for the map and climate. */
    public double coarse(int bx, int bz) {
        if (earth == null) return meters(bx, bz);
        return earth.overview(bx / (double) widthBlocks() + 0.5, bz / (halfHeight() * 2) + 0.5);
    }

    public int surface(int bx, int bz) { return surfaceAt(meters(bx, bz)); }

    public int surfaceAt(double m) {
        return SEA + (int) Math.max(-110, Math.min(TOP - SEA, m * (m > 0 ? VERTICAL : 0.025)));
    }

    public double temperature(int bx, int bz) { return temperatureAt(bz, meters(bx, bz)); }

    public double temperatureAt(int bz, double m) {
        double lat = Math.min(1, Math.abs(bz) / halfHeight());
        return 30 - 55 * lat * lat - 6.5 * Math.max(0, m) / 1000;
    }

    /** 0 = dry, 1 = wet. Wind bands pick the direction moisture comes from. */
    public double moisture(int bx, int bz) {
        double lat = Math.abs(bz) / halfHeight() * 90;
        int upwind = lat < 30 || lat > 60 ? 1 : -1;
        double wet = 1;
        for (int i = 1; i <= 24; i++) {
            double m = coarse(bx + upwind * i * (int) (halfHeight() / 64), bz);
            if (m < 0) break;
            wet -= 0.025 + (m > 2000 ? 0.1 : 0);
        }
        if (lat < 10) wet += 0.35;
        if (lat > 18 && lat < 33) wet -= 0.35;
        return Math.max(0, Math.min(1, wet));
    }
}
