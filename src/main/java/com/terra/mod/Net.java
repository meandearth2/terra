package com.terra.mod;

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
    public static final int MW = 512, MH = 256;

    public record MapData(int blocksPerPixel, int[] colors) {}
    public record Teleport(int x, int z) {}

    private static final SimpleChannel CH = NetworkRegistry.newSimpleChannel(
            new ResourceLocation("terra", "main"), () -> "1", "1"::equals, "1"::equals);

    static void register() {
        CH.registerMessage(0, MapData.class,
                (m, b) -> { b.writeInt(m.blocksPerPixel); b.writeVarIntArray(m.colors); },
                b -> new MapData(b.readInt(), b.readVarIntArray()),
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
        int bpp = planet != null ? planet.widthBlocks() / MW : 64;
        var sampler = level.getChunkSource().randomState().sampler();
        int[] out = new int[MW * MH];
        for (int y = 0; y < MH; y++) for (int x = 0; x < MW; x++) {
            int bx = (x - MW / 2) * bpp, bz = (y - MH / 2) * bpp;
            if (planet != null) {
                double m = planet.coarse(bx, bz);
                out[y * MW + x] = m < 0 ? (m < -2000 ? 0x123A6B : 0x2A6FB0)
                        : planet.temperatureAt(bz, m) < -3 ? 0xF0F4F7
                        : m > 3000 ? 0x8C7B6B : m > 1200 ? 0xA89060
                        : planet.moisture(bx, bz) < 0.3 ? 0xD9C27E : 0x4F8F45;
            } else {
                out[y * MW + x] = color(gen.getBiomeSource().getNoiseBiome(bx >> 2, 16, bz >> 2, sampler));
            }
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
