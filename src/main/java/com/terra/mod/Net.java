package com.terra.mod;

import java.io.*;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

public final class Net {
    public static final int MW = 768, MH = 384;

    public record MapData(double blocksPerPixel, int[] colors) {}
    public record Teleport(int x, int z) {}

    private static final SimpleChannel CH = NetworkRegistry.newSimpleChannel(
            new ResourceLocation("terra", "main"), () -> "1", "1"::equals, "1"::equals);

    /** RGB bytes, compressed to stay under the packet size limit. */
    private static byte[] pack(int[] colors) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DeflaterOutputStream z = new DeflaterOutputStream(bytes)) {
            for (int c : colors) { z.write(c >> 16); z.write(c >> 8); z.write(c); }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    private static int[] unpack(byte[] data) {
        try (InflaterInputStream z = new InflaterInputStream(new ByteArrayInputStream(data))) {
            byte[] raw = z.readNBytes(MW * MH * 3);
            int[] out = new int[MW * MH];
            for (int i = 0; i < out.length; i++)
                out[i] = (raw[i * 3] & 255) << 16 | (raw[i * 3 + 1] & 255) << 8 | (raw[i * 3 + 2] & 255);
            return out;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static void register() {
        CH.registerMessage(0, MapData.class,
                (m, b) -> { b.writeDouble(m.blocksPerPixel); b.writeByteArray(pack(m.colors)); },
                b -> new MapData(b.readDouble(), unpack(b.readByteArray())),
                (m, ctx) -> {
                    ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                            () -> () -> ClientMap.open(m)));
                    ctx.get().setPacketHandled(true);
                });
        CH.registerMessage(1, Teleport.class,
                (m, b) -> { b.writeInt(m.x); b.writeInt(m.z); },
                b -> new Teleport(b.readInt(), b.readInt()),
                (m, ctx) -> {
                    ctx.get().enqueueWork(() -> teleport(ctx.get().getSender(), m));
                    ctx.get().setPacketHandled(true);
                });
    }

    static void sendTeleport(int x, int z) { CH.sendToServer(new Teleport(x, z)); }

    private static void teleport(ServerPlayer p, Teleport t) {
        if (p == null || !p.hasPermissions(2) || Math.abs(t.x) > 29_000_000 || Math.abs(t.z) > 29_000_000) return;
        ServerLevel level = p.serverLevel();
        level.getChunk(t.x >> 4, t.z >> 4); // generate before reading the height
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, t.x, t.z);
        p.teleportTo(level, t.x + 0.5, y + 1, t.z + 0.5, p.getYRot(), p.getXRot());
    }

    /** Terra worlds show the whole planet; other worlds show about 32 km x 16 km around 0,0. */
    static void sendMap(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        var gen = level.getChunkSource().getGenerator();
        Planet planet = gen instanceof PlanetGenerator g ? Planet.get(g.gaia) : null;
        double bpp = planet != null ? planet.widthBlocks() / (double) MW : 42;
        var sampler = level.getChunkSource().randomState().sampler();
        int[] out = new int[MW * MH];
        double seconds = level.getGameTime() / 20.0;
        for (int y = 0; y < MH; y++) for (int x = 0; x < MW; x++) {
            int bx = (int) ((x - MW / 2) * bpp), bz = (int) ((y - MH / 2) * bpp);
            if (planet == null) {
                out[y * MW + x] = color(gen.getBiomeSource().getNoiseBiome(bx >> 2, 16, bz >> 2, sampler));
                continue;
            }
            double m = planet.coarse(bx, bz);
            double t = planet.temperatureAt(bx, bz, m), wet = planet.moisture(bx, bz);
            double slope = m - planet.coarse((int) (bx - bpp), (int) (bz - bpp));
            double grain = PlanetSim.fbm(7, x, y, 16);
            int c = planet.isGaia() ? EarthColors.rgb(planet.u(bx), planet.v(bz))
                    : MapColors.color(m, t, wet, slope, grain);
            if (planet.climate().raining(planet.seed(), planet.u(bx), planet.v(bz), seconds)) c = MapColors.mix(c, 0xDDE3EA, 0.45);
            out[y * MW + x] = c;
        }
        CH.send(PacketDistributor.PLAYER.with(() -> p), new MapData(bpp, out));
    }

    private static int color(Holder<Biome> b) {
        if (b.is(BiomeTags.IS_OCEAN) || b.is(BiomeTags.IS_RIVER)) return 0x2A6FB0;
        if (b.is(BiomeTags.IS_MOUNTAIN)) return 0x8C7B6B;
        if (b.is(BiomeTags.IS_FOREST) || b.is(BiomeTags.IS_TAIGA) || b.is(BiomeTags.IS_JUNGLE)) return 0x2F6B35;
        if (b.value().getBaseTemperature() > 1.5f) return 0xD9C27E;
        if (b.value().getBaseTemperature() < 0.15f) return 0xF0F4F7;
        return 0x6FA653;
    }
}
