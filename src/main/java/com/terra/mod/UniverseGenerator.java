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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;

/** Empty space with one flat patch of surface for each star and planet, spaced far apart along x. */
public class UniverseGenerator extends ChunkGenerator {
    public static final Codec<UniverseGenerator> CODEC = RecordCodecBuilder.create(i -> i.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(g -> g.biomeSource)
    ).apply(i, UniverseGenerator::new));

    public UniverseGenerator(BiomeSource source) { super(source); }

    @Override protected Codec<? extends ChunkGenerator> codec() { return CODEC; }

    private static BlockState state(Universe.Mat m) {
        Block b = switch (m) {
            case AIR -> Blocks.AIR; case STONE -> Blocks.STONE; case DEEPSLATE -> Blocks.DEEPSLATE; case BASALT -> Blocks.SMOOTH_BASALT;
            case BLACKSTONE -> Blocks.BLACKSTONE; case MAGMA -> Blocks.MAGMA_BLOCK; case RED_SAND -> Blocks.RED_SAND;
            case RED_STONE -> Blocks.RED_SANDSTONE; case SAND -> Blocks.SAND; case SANDSTONE -> Blocks.SANDSTONE;
            case GRAVEL -> Blocks.GRAVEL; case ANDESITE -> Blocks.ANDESITE; case SNOW -> Blocks.SNOW_BLOCK;
            case PACKED_ICE -> Blocks.PACKED_ICE; case BLUE_ICE -> Blocks.BLUE_ICE; case WATER -> Blocks.WATER;
            case GRASS -> Blocks.GRASS_BLOCK; case FOREST -> Blocks.MOSS_BLOCK; case CALCITE -> Blocks.CALCITE; case TUFF -> Blocks.TUFF;
            case TERRACOTTA -> Blocks.TERRACOTTA; case BROWN -> Blocks.BROWN_TERRACOTTA; case ORANGE -> Blocks.ORANGE_CONCRETE;
            case WHITE -> Blocks.WHITE_CONCRETE; case LIGHT_BLUE -> Blocks.LIGHT_BLUE_CONCRETE; case BLUE -> Blocks.BLUE_CONCRETE;
            case CYAN -> Blocks.CYAN_CONCRETE; case GLOW_RED -> Blocks.SHROOMLIGHT; case GLOW_ORANGE -> Blocks.OCHRE_FROGLIGHT;
            case GLOW_YELLOW -> Blocks.GLOWSTONE; case GLOW_WHITE -> Blocks.SEA_LANTERN; case GLASS -> Blocks.GLASS;
        };
        return b.defaultBlockState();
    }

    /** Stars and gas planets get a glass viewing deck high above them. */
    private static BlockState block(int y, Universe.Column c, boolean solid, int x, int z) {
        if (y == c.top() - 48) return Blocks.BEDROCK.defaultBlockState();
        if (y > c.top()) {
            if (!solid && y == 128 && Math.abs(x) < 24 && Math.abs(z) < 24) return Blocks.GLASS.defaultBlockState();
            return y <= c.waterTo() ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState();
        }
        return state(y > c.top() - 3 ? c.surface() : c.under());
    }

    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(Executor ex, Blender blender, RandomState rs,
                                                        StructureManager sm, ChunkAccess chunk) {
        return CompletableFuture.supplyAsync(() -> {
            Heightmap floor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
            Heightmap surf = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);
            for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
                int wx = chunk.getPos().getMinBlockX() + x, wz = chunk.getPos().getMinBlockZ() + z;
                int body = Universe.bodyAt(wx, wz);
                if (body < 0) continue;
                int lx = wx - body * Universe.SPACING;
                Universe.Column c = Universe.column(body, lx, wz);
                boolean solid = Universe.solid(Universe.BODIES.get(body));
                for (int y = c.top() - 48; y <= (solid ? Math.max(c.top(), c.waterTo()) : 128); y++) {
                    BlockState s = block(y, c, solid, lx, wz);
                    if (s.isAir()) continue;
                    chunk.getSection(chunk.getSectionIndex(y)).setBlockState(x, y & 15, z, s, false);
                    floor.update(x, y, z, s);
                    surf.update(x, y, z, s);
                }
            }
            return chunk;
        }, ex);
    }

    @Override public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor level, RandomState rs) {
        int body = Universe.bodyAt(x, z);
        return body < 0 ? getMinY() : Universe.column(body, x - body * Universe.SPACING, z).top() + 1;
    }

    @Override public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor level, RandomState rs) {
        BlockState[] col = new BlockState[level.getHeight()];
        java.util.Arrays.fill(col, Blocks.AIR.defaultBlockState());
        return new NoiseColumn(level.getMinBuildHeight(), col);
    }

    @Override public void applyCarvers(WorldGenRegion r, long seed, RandomState rs, BiomeManager bm,
                                       StructureManager sm, ChunkAccess c, GenerationStep.Carving step) {}
    @Override public void buildSurface(WorldGenRegion r, StructureManager sm, RandomState rs, ChunkAccess c) {}
    @Override public void spawnOriginalMobs(WorldGenRegion r) {}
    @Override public int getGenDepth() { return 2112; }
    @Override public int getSeaLevel() { return Universe.SEA; }
    @Override public int getMinY() { return -1152; }
    @Override public void addDebugScreenInfo(List<String> list, RandomState rs, BlockPos pos) {
        int body = Universe.bodyAt(pos.getX(), pos.getZ());
        list.add("Terra universe: " + (body < 0 ? "empty space" : Universe.BODIES.get(body).name()));
    }
}
