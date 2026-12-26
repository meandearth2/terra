package com.terra.mod;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.zip.GZIPInputStream;

/** Pearson airport, converted to blocks from a .bbmodel by convert_bbmodel.py (16 model units = 1 block). */
final class PearsonModel {
    private static int x0, z0, width, depth;
    private static Cities.Mat[] ground;
    private static byte[][] heights;
    private static Cities.Mat[][] mats;

    private static synchronized void load() {
        if (ground != null) return;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(
                new GZIPInputStream(PearsonModel.class.getResourceAsStream("/pearson.bin"))))) {
            x0 = in.readInt(); z0 = in.readInt(); width = in.readInt(); depth = in.readInt();
            Cities.Mat[] palette = new Cities.Mat[in.readUnsignedByte()];
            for (int i = 0; i < palette.length; i++) palette[i] = Cities.Mat.valueOf(in.readUTF());
            Cities.Mat[] g = new Cities.Mat[width * depth];
            heights = new byte[width * depth][];
            mats = new Cities.Mat[width * depth][];
            for (int i = 0; i < g.length; i++) {
                int surface = in.readUnsignedByte(), count = in.readUnsignedByte();
                g[i] = surface == 255 ? Cities.Mat.GRASS : palette[surface];
                heights[i] = new byte[count];
                mats[i] = new Cities.Mat[count];
                for (int k = 0; k < count; k++) {
                    heights[i][k] = in.readByte();
                    mats[i][k] = palette[in.readUnsignedByte()];
                }
            }
            ground = g;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** x is blocks east and z blocks south in model space; returns null outside the model. */
    static Cities.Column at(int x, int z, int groundY) {
        load();
        int i = x - x0, j = z - z0;
        if (i < 0 || j < 0 || i >= width || j >= depth) return null;
        int at = j * width + i, count = heights[at].length;
        return new Cities.Column(false, groundY, ground[at], count == 0 ? 0 : heights[at][count - 1], h -> {
            for (int k = 0; k < count; k++) if (heights[at][k] == h) return mats[at][k];
            return null;
        });
    }
}
