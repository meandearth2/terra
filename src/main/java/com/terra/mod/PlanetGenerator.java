package com.terra.mod;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.*;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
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

    /** Replaces the natural column with the city one: flattens hills, fills water, raises buildings. */
    private void buildCity(ChunkAccess chunk, int x, int z, int natural, int top, Cities.Column c,
                           Heightmap floor, Heightmap surf) {
        BlockState air = Blocks.AIR.defaultBlockState();
        for (int y = top + 1; y <= Math.max(natural, Planet.SEA); y++) put(chunk, x, y, z, air);
        if (c.water()) {
            for (int y = top + 1; y <= c.ground(); y++) put(chunk, x, y, z, Blocks.WATER.defaultBlockState());
            surf.update(x, c.ground(), z, Blocks.WATER.defaultBlockState());
            return;
        }
        BlockState street = state(c.surface());
        put(chunk, x, top, z, street);
        floor.update(x, top, z, street);
        surf.update(x, top, z, street);
        for (int h = 1; h <= c.height(); h++) {
            Cities.Mat mat = c.body().apply(h);
            if (mat == null) continue;
            BlockState s = state(mat);
            put(chunk, x, top + h, z, s);
            floor.update(x, top + h, z, s);
            surf.update(x, top + h, z, s);
        }
    }

    private static void put(ChunkAccess chunk, int x, int y, int z, BlockState s) {
        chunk.getSection(chunk.getSectionIndex(y)).setBlockState(x, y & 15, z, s, false);
    }

    private static BlockState state(Cities.Mat m) {
        BlockState block = (switch (m) {
            case GRASS -> Blocks.GRASS_BLOCK;
            case LEAVES -> Blocks.OAK_LEAVES;
            case LOG -> Blocks.OAK_LOG;
            case PAVEMENT -> Blocks.SMOOTH_STONE;
            case APRON -> Blocks.LIGHT_GRAY_CONCRETE;
            case RUNWAY -> Blocks.BLACK_CONCRETE;
            case PAINT, WHITE -> Blocks.WHITE_CONCRETE;
            case YELLOW -> Blocks.YELLOW_CONCRETE;
            case RED -> Blocks.RED_CONCRETE;
            case CONCRETE -> Blocks.LIGHT_GRAY_CONCRETE;
            case STONE -> Blocks.STONE_BRICKS;
            case GRANITE -> Blocks.POLISHED_ANDESITE;
            case STEEL -> Blocks.IRON_BLOCK;
            case GLASS -> Blocks.LIGHT_GRAY_STAINED_GLASS;
            case BLUE_GLASS -> Blocks.LIGHT_BLUE_STAINED_GLASS;
            case DARK_GLASS -> Blocks.GRAY_STAINED_GLASS;
            case COPPER -> Blocks.OXIDIZED_COPPER;
            case GOLD -> Blocks.GOLD_BLOCK;
            case LAMP -> Blocks.SEA_LANTERN;
            case GRAY -> Blocks.GRAY_CONCRETE;
            case BLUE -> Blocks.BLUE_CONCRETE;
            case ORANGE -> Blocks.ORANGE_CONCRETE;
            case GREEN -> Blocks.GREEN_CONCRETE;
        }).defaultBlockState();
        // leaves placed by the city must not decay
        return block.hasProperty(BlockStateProperties.PERSISTENT) ? block.setValue(BlockStateProperties.PERSISTENT, true) : block;
    }

    /** Sand on the shelf, gravel down the slope, then fine mud and clay with bare rock in the trenches. */
    private BlockState seaFloor(int top) {
        int depth = Planet.SEA - top; // 1 block = 10 m
        int patch = Math.floorMod(top * 31, 17); // bands that follow the contours
        if (depth < 20) return Blocks.SAND.defaultBlockState();
        if (depth < 150) return (patch < 5 ? Blocks.CLAY : Blocks.GRAVEL).defaultBlockState();
        if (depth < 600) return (patch < 3 ? Blocks.TUFF : patch < 8 ? Blocks.MUD : Blocks.CLAY).defaultBlockState();
        return (patch < 6 ? Blocks.SMOOTH_BASALT : Blocks.DEEPSLATE).defaultBlockState();
    }

    /** Sunlight stops around 200 m, so strip any plants and coral the game puts below that. */
    @Override public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk, StructureManager sm) {
        if (Planet.get(gaia).city(chunk.getPos().getMiddleBlockX(), chunk.getPos().getMiddleBlockZ()) != null) return;
        super.applyBiomeDecoration(level, chunk, sm);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            int wx = chunk.getPos().getMinBlockX() + x, wz = chunk.getPos().getMinBlockZ() + z;
            int top = Planet.get(gaia).surface(wx, wz);
            if (top >= Planet.SEA - 20) continue;
            for (int y = top + 1; y <= Math.min(top + 30, Planet.SEA - 20); y++) {
                BlockState s = level.getBlockState(pos.set(wx, y, wz));
                if (!s.getFluidState().isEmpty() && !s.is(Blocks.WATER))
                    level.setBlock(pos, Blocks.WATER.defaultBlockState(), 2);
            }
        }
    }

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
            if (sea) return seaFloor(top);
            if (temp < -12) return Blocks.SNOW_BLOCK.defaultBlockState();
            if (peak) return Blocks.STONE.defaultBlockState();
            if (top <= Planet.SEA + 2 || desert) return Blocks.SAND.defaultBlockState();
            return Blocks.GRASS_BLOCK.defaultBlockState();
        }
        if (sea && y > top - 4) return Blocks.CLAY.defaultBlockState();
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
                int natural = p.surfaceAt(m);
                Cities.Column city = p.city(wx, wz);
                int top = city == null ? natural : city.water() ? city.ground() - 12 : city.ground();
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
                if (city != null) buildCity(chunk, x, z, natural, top, city, floor, surf);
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
    @Override public void createStructures(RegistryAccess access, ChunkGeneratorStructureState state,
                                           StructureManager sm, ChunkAccess chunk, StructureTemplateManager templates) {
        if (Planet.get(gaia).city(chunk.getPos().getMiddleBlockX(), chunk.getPos().getMiddleBlockZ()) != null) return;
        super.createStructures(access, state, sm, chunk, templates);
    }

    @Override public void buildSurface(WorldGenRegion r, StructureManager sm, RandomState rs, ChunkAccess c) {}
    @Override public void spawnOriginalMobs(WorldGenRegion r) {}
    @Override public int getGenDepth() { return 2112; }
    @Override public int getSeaLevel() { return Planet.SEA; }
    @Override public int getMinY() { return -1152; }
    @Override public void addDebugScreenInfo(List<String> list, RandomState rs, BlockPos pos) {
        list.add("Terra elevation: " + (int) Planet.get(gaia).meters(pos.getX(), pos.getZ()) + " m");
    }
}
