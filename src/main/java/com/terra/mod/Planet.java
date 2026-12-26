package com.terra.mod;

import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraftforge.fml.loading.FMLPaths;

/** Block-space view of the planet: 64 blocks per grid cell, about 65 km x 33 km. */
public final class Planet {
    public static final int CELL = 64, SEA = 63, TOP = 955;
    public static final double VERTICAL = 0.1; // blocks per meter of real elevation
    private static long seed;
    private static Planet realistic, gaia;
    public static boolean gaiaMissing;

    private final float[] elev;   // Realistic
    private final EarthData earth; // Gaia
    private Bathymetry seaFloor;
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
        if (realistic == null) realistic = new Planet(PlanetSim.run(seed, TerraMod.MILLION_YEARS.get(), TerraMod.OCEAN_PERCENT.get()), null,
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
                    Planet p = new Planet(null, d, d.width, d.height, TerraMod.GAIA_BLOCKS_PER_PIXEL.get());
                    try {
                        p.seaFloor = new Bathymetry(dir.resolve("bathymetry"));
                    } catch (Exception ex) {
                        System.out.println("[Terra] no sea floor data, using a flat 3700 m ocean: " + ex);
                    }
                    return p;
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
        if (earth != null) return seaDepth(earth.get(x, y), (x + 0.5) / w, (y + 0.5) / h);
        return elev[Math.max(0, Math.min(h - 1, y)) * w + Math.floorMod(x, w)];
    }

    /** The heightmap says where the ocean is; the sea floor data says how deep. */
    private float seaDepth(float m, double u, double v) {
        if (m >= 0) return m;
        return seaFloor == null ? -3700 : (float) Math.min(-10, seaFloor.depth(u, v));
    }

    public boolean isGaia() { return earth != null; }

    public boolean isDesert(int bx, int bz, double temp) {
        if (earth != null) return EarthColors.cover(u(bx), v(bz)) == EarthColors.Cover.DESERT;
        return temp > 12 && moisture(bx, bz) < 0.22;
    }

    /** The city column here, or null. Cities exist only on Gaia. */
    public Cities.Column city(int bx, int bz) {
        return earth == null ? null : Cities.at(bx, bz, 40_075_000.0 / widthBlocks());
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
        double rough = earth != null ? (m > 0 ? 8 + m * 0.02 : 12) : 15 + Math.max(0, m) * 0.12;
        double nx = bx / 4.0, nz = bz / 4.0;
        if (earth == null && m < -1000) { // Gaia already has the real sea floor
            double peak = PlanetSim.noise(seed + 11, nx, nz, 64);
            if (peak > 0.6) m = Math.min(-300, m + Math.pow((peak - 0.6) / 0.4, 1.5) * 2500);
            m += 90 * PlanetSim.noise(seed + 12, nx, nz, 16);
        }
        return m + rough * (PlanetSim.noise(seed + 9, nx, nz, 8) + 0.4 * PlanetSim.noise(seed + 10, nx * 4, nz * 4, 8));
    }

    /** Cheap, coarse elevation for the map and climate. */
    public double coarse(int bx, int bz) {
        if (earth == null) return meters(bx, bz);
        double u = bx / (double) widthBlocks() + 0.5, v = bz / (halfHeight() * 2) + 0.5;
        return seaDepth(earth.overview(u, v), u, v);
    }

    public int surface(int bx, int bz) {
        Cities.Column c = city(bx, bz);
        if (c != null) return c.water() ? c.ground() - 12 : c.ground();
        return surfaceAt(meters(bx, bz));
    }

    public int surfaceAt(double m) {
        return SEA + (int) Math.max(-1095, Math.min(TOP - SEA, m * VERTICAL));
    }

    private Climate climate;

    public synchronized Climate climate() {
        if (climate == null) climate = new Climate((u, v) -> (float) coarse(
                (int) ((u - 0.5) * widthBlocks()), (int) ((v - 0.5) * halfHeight() * 2)));
        return climate;
    }

    public double u(double bx) { return bx / widthBlocks() + 0.5; }
    public double v(double bz) { return Math.max(0, Math.min(1, bz / (halfHeight() * 2) + 0.5)); }

    public double temperature(int bx, int bz) { return temperatureAt(bx, bz, meters(bx, bz)); }

    public double temperatureAt(int bx, int bz, double m) {
        return climate().seaLevelTemp(u(bx), v(bz)) - 6.5 * Math.max(0, m) / 1000;
    }

    /** 0 = dry, 1 = wet. */
    public double moisture(int bx, int bz) { return climate().rain(u(bx), v(bz)); }

    public long seed() { return seed; }
}
