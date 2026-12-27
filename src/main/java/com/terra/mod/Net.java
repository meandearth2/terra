package com.terra.mod;

import java.io.*;
import java.util.PriorityQueue;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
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
    public record OpenSpace() {}
    public record Travel(int body) {}
    public record Here(int body) {}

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
        CH.registerMessage(2, OpenSpace.class, (m, b) -> {}, b -> new OpenSpace(), (m, ctx) -> {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientSpace.open()));
            ctx.get().setPacketHandled(true);
        });
        CH.registerMessage(3, Travel.class, (m, b) -> b.writeInt(m.body), b -> new Travel(b.readInt()), (m, ctx) -> {
            ctx.get().enqueueWork(() -> Space.travel(ctx.get().getSender(), m.body));
            ctx.get().setPacketHandled(true);
        });
        CH.registerMessage(4, Here.class, (m, b) -> b.writeInt(m.body), b -> new Here(b.readInt()), (m, ctx) -> {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientSpace.here = m.body));
            ctx.get().setPacketHandled(true);
        });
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

    static void sendOpenSpace(ServerPlayer p) { CH.send(PacketDistributor.PLAYER.with(() -> p), new OpenSpace()); }
    static void sendHere(ServerPlayer p, int body) { CH.send(PacketDistributor.PLAYER.with(() -> p), new Here(body)); }
    static void sendTravel(int body) { CH.sendToServer(new Travel(body)); }

    static void sendTeleport(int x, int z) { CH.sendToServer(new Teleport(x, z)); }

    private static void teleport(ServerPlayer p, Teleport t) {
        if (p == null || Math.abs(t.x) > 29_000_000 || Math.abs(t.z) > 29_000_000) return;
        if (!p.hasPermissions(2)) {
            p.sendSystemMessage(Component.literal("Teleporting needs cheats turned on."));
            return;
        }
        goTo(p, t.x, t.z, Heightmap.Types.MOTION_BLOCKING);
    }

    private static void goTo(ServerPlayer p, int x, int z, Heightmap.Types type) {
        ServerLevel level = p.serverLevel();
        level.getChunk(x >> 4, z >> 4); // generate before reading the height
        int y = level.getHeight(type, x, z);
        p.stopRiding();
        p.teleportTo(level, x + 0.5, y + 1, z + 0.5, p.getYRot(), p.getXRot());
        p.fallDistance = 0;
    }

    /** /goto name: jump to a landmark or airport on Gaia. */
    static int visit(ServerPlayer p, Cities.Site site) {
        if (!(p.serverLevel().getChunkSource().getGenerator() instanceof PlanetGenerator gen) || !gen.gaia) {
            p.sendSystemMessage(Component.literal("These places are only in Gaia worlds."));
            return 0;
        }
        int[] at = Cities.blockOf(site, 40_075_000.0 / Planet.get(true).widthBlocks());
        goTo(p, at[0], at[1], Heightmap.Types.MOTION_BLOCKING);
        p.setYRot(180); // look north, toward the landmark
        p.teleportTo(p.serverLevel(), p.getX(), p.getY(), p.getZ(), 180, -20);
        return 1;
    }

    /** /peak (sign 1) and /deep (sign -1): find the planet's highest or lowest point and go there. */
    static int extreme(ServerPlayer p, int sign) {
        if (!(p.serverLevel().getChunkSource().getGenerator() instanceof PlanetGenerator gen)) {
            p.sendSystemMessage(Component.literal("This only works in the overworld of a Realistic or Gaia world."));
            return 0;
        }
        Planet planet = Planet.get(gen.gaia);
        int step = planet.widthBlocks() / 1024;
        // coarse pass over the whole planet, keeping the best few spots
        PriorityQueue<double[]> best = new PriorityQueue<>((a, b) -> Double.compare(a[0], b[0]));
        for (int i = 0; i < 1024; i++) for (int j = 0; j < 512; j++) {
            int x = (i - 512) * step, z = (j - 256) * step;
            best.add(new double[]{sign * planet.coarse(x, z), x, z});
            if (best.size() > 12) best.poll();
        }
        // then search closely around each of them
        double top = -Double.MAX_VALUE;
        int bx = 0, bz = 0, fine = Math.max(1, step / 40);
        for (double[] spot : best)
            for (int dx = -step; dx <= step; dx += fine) for (int dz = -step; dz <= step; dz += fine) {
                int x = (int) spot[1] + dx, z = (int) spot[2] + dz;
                double v = sign * planet.meters(x, z);
                if (v > top) { top = v; bx = x; bz = z; }
            }
        if (sign < 0) { // so you can survive and see down there
            p.addEffect(new MobEffectInstance(MobEffects.WATER_BREATHING, 20 * 600));
            p.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 20 * 600));
        }
        goTo(p, bx, bz, sign > 0 ? Heightmap.Types.MOTION_BLOCKING : Heightmap.Types.OCEAN_FLOOR);
        String text = (sign > 0 ? "Highest point: " : "Deepest point: ") + Math.round(sign * top) + " m";
        p.sendSystemMessage(Component.literal(text + " at x " + bx + ", z " + bz));
        return 1;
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
