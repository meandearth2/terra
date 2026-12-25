package com.terra.mod;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.*;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;

public class PlanetGenerator extends ChunkGenerator {
    public static final Codec<PlanetGenerator> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.BOOL.fieldOf("gaia").forGetter(g -> g.gaia),
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(g -> g.biomeSource)
    ).apply(i, PlanetGenerator::new));

    public final boolean gaia;

    public PlanetGenerator(boolean gaia, BiomeSource source) { super(source); this.gaia = gaia; }

    @Override protected Codec<? extends ChunkGenerator> codec() { return CODEC; }

    /** Only a crust is generated under the surface, which saves a lot of work on slow computers. */
    private int bottom(int top) { return Math.max(getMinY(), top - 96); }

    /** Rock layers: basalt under oceans, granite in mountain cores, sedimentary bands in lowlands. */
    private BlockState block(int y, int top, double temp, boolean desert) {
        if (y < bottom(top)) return Blocks.AIR.defaultBlockState();
        if (y == bottom(top)) return Blocks.BEDROCK.defaultBlockState();
        if (y > top) return y <= Planet.SEA ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState();
        if (y < top - 64) return Blocks.DEEPSLATE.defaultBlockState();
        boolean sea = top < Planet.SEA, peak = top > 360;
        if (y == top) {
            if (sea) return Blocks.GRAVEL.defaultBlockState();
            if (temp < -12) return Blocks.SNOW_BLOCK.defaultBlockState();
            if (peak) return Blocks.STONE.defaultBlockState();
            if (top <= Planet.SEA + 2 || desert) return Blocks.SAND.defaultBlockState();
            return Blocks.GRASS_BLOCK.defaultBlockState();
        }
        if (y > top - 4 && !peak) return Blocks.DIRT.defaultBlockState();
        if (sea) return Blocks.BASALT.defaultBlockState();
        if (peak) return Blocks.GRANITE.defaultBlockState();
        int band = Math.floorMod(y, 24);
        return (band < 3 ? Blocks.SANDSTONE : band > 20 ? Blocks.CALCITE : Blocks.STONE).defaultBlockState();
    }

    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(Executor ex, Blender blender, RandomState rs,
                                                        StructureManager sm, ChunkAccess chunk) {
        return CompletableFuture.supplyAsync(() -> {
            Planet p = Planet.get(gaia);
            Heightmap floor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
            Heightmap surf = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);
            for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
                int wx = chunk.getPos().getMinBlockX() + x, wz = chunk.getPos().getMinBlockZ() + z;
                double m = p.meters(wx, wz);
                int top = p.surfaceAt(m);
                double temp = p.temperatureAt(wx, wz, m);
                boolean desert = p.isDesert(wx, wz, temp);
                for (int y = bottom(top); y <= Math.max(top, Planet.SEA); y++) {
                    BlockState s = block(y, top, temp, desert);
                    // writing straight into the chunk section is much faster than chunk.setBlockState
                    chunk.getSection(chunk.getSectionIndex(y)).setBlockState(x, y & 15, z, s, false);
                }
                floor.update(x, top, z, block(top, top, temp, desert));
                int high = Math.max(top, Planet.SEA);
                surf.update(x, high, z, block(high, top, temp, desert));
            }
            return chunk;
        }, ex);
    }

    @Override public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor level, RandomState rs) {
        int top = Planet.get(gaia).surface(x, z);
        boolean floor = type == Heightmap.Types.OCEAN_FLOOR || type == Heightmap.Types.OCEAN_FLOOR_WG;
        return (floor ? top : Math.max(top, Planet.SEA)) + 1;
    }

    @Override public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor level, RandomState rs) {
        Planet p = Planet.get(gaia);
        int top = p.surface(x, z);
        double temp = p.temperature(x, z);
        boolean desert = p.isDesert(x, z, temp);
        BlockState[] col = new BlockState[level.getHeight()];
        for (int i = 0; i < col.length; i++) col[i] = block(level.getMinBuildHeight() + i, top, temp, desert);
        return new NoiseColumn(level.getMinBuildHeight(), col);
    }

    @Override public void applyCarvers(WorldGenRegion r, long seed, RandomState rs, BiomeManager bm,
                                       StructureManager sm, ChunkAccess c, GenerationStep.Carving step) {}
    @Override public void buildSurface(WorldGenRegion r, StructureManager sm, RandomState rs, ChunkAccess c) {}
    @Override public void spawnOriginalMobs(WorldGenRegion r) {}
    @Override public int getGenDepth() { return 2112; }
    @Override public int getSeaLevel() { return Planet.SEA; }
    @Override public int getMinY() { return -1152; }
    @Override public void addDebugScreenInfo(List<String> list, RandomState rs, BlockPos pos) {
        list.add("Terra elevation: " + (int) Planet.get(gaia).meters(pos.getX(), pos.getZ()) + " m");
    }
}
