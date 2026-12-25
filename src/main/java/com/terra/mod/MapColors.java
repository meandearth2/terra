package com.terra.mod;

/** Satellite-photo style colors for the world map. Plain Java. */
public final class MapColors {
    /** meters elevation, temperature C, wetness 0..1, height change from the north-west, grain -1..1 */
    public static int color(double m, double t, double wet, double slope, double grain) {
        if (m < 0) {
            int sea = mix(0x17406B, 0x0A0F33, -m / 1500);
            return mix(sea, 0x141B48, (m + 6000) > 0 ? (m + 4500) / 4500 * 0.6 : 0);
        }
        double w = wet + grain * 0.12;
        int c = w < 0.3 ? mix(0xE3C992, 0xA8895C, (w - 0.08) / 0.22)       // sand to dry steppe
                : w < 0.55 ? mix(0xA8895C, 0x556B2C, (w - 0.3) / 0.25)     // steppe to grassland
                : mix(0x556B2C, 0x1C3D14, (w - 0.55) / 0.35);              // grassland to forest
        c = mix(c, 0x3E4A2A, (12 - t) / 12);                               // dark northern forest
        c = mix(c, 0x857760, (1 - t) / 8);                                 // tundra
        c = mix(c, 0x8C7560, (m - 1000) / 3000);                           // bare mountains
        c = mix(c, 0xF2F5F8, (-11 - t) / 5);                                // snow and ice
        return mix(c, slope > 0 ? 0xFFF4DD : 0x000000, Math.min(0.4, Math.abs(slope) / 1800));
    }

    public static int mix(int a, int b, double t) {
        t = Math.max(0, Math.min(1, t));
        int r = (int) ((a >> 16 & 255) * (1 - t) + (b >> 16 & 255) * t);
        int g = (int) ((a >> 8 & 255) * (1 - t) + (b >> 8 & 255) * t);
        int bl = (int) ((a & 255) * (1 - t) + (b & 255) * t);
        return r << 16 | g << 8 | bl;
    }
}
