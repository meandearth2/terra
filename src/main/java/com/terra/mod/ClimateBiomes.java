package com.terra.mod;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;

public class ClimateBiomes extends BiomeSource {
    public static final Codec<ClimateBiomes> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.BOOL.fieldOf("gaia").forGetter(s -> s.gaia),
            RegistryOps.retrieveGetter(Registries.BIOME)
    ).apply(i, ClimateBiomes::new));

    private static final List<ResourceKey<Biome>> ALL = List.of(Biomes.OCEAN, Biomes.FROZEN_OCEAN, Biomes.WARM_OCEAN,
            Biomes.BEACH, Biomes.SNOWY_PLAINS, Biomes.FROZEN_PEAKS, Biomes.STONY_PEAKS, Biomes.TAIGA, Biomes.PLAINS,
            Biomes.FOREST, Biomes.DESERT, Biomes.SAVANNA, Biomes.JUNGLE,
            Biomes.DEEP_OCEAN);

    private final boolean gaia;
    // The game asks for the biome hundreds of times up each column, so work it out only once.
    private final ConcurrentHashMap<Long, ResourceKey<Biome>> columns = new ConcurrentHashMap<>();
    private final HolderGetter<Biome> biomes;

    public ClimateBiomes(boolean gaia, HolderGetter<Biome> biomes) { this.gaia = gaia; this.biomes = biomes; }

    @Override protected Codec<? extends BiomeSource> codec() { return CODEC; }

    @Override protected Stream<Holder<Biome>> collectPossibleBiomes() {
        return ALL.stream().map(k -> (Holder<Biome>) biomes.getOrThrow(k));
    }

    @Override public Holder<Biome> getNoiseBiome(int qx, int qy, int qz, Climate.Sampler sampler) {
        if (columns.size() > 100_000) columns.clear();
        long key = (long) qx << 32 | (qz & 0xFFFFFFFFL);
        return biomes.getOrThrow(columns.computeIfAbsent(key, k -> pick(qx << 2, qz << 2)));
    }

    private ResourceKey<Biome> pick(int x, int z) {
        Planet p = Planet.get(gaia);
        double m = p.meters(x, z), t = p.temperatureAt(x, z, m);
        if (m < -200) return Biomes.DEEP_OCEAN;
        if (m < 0) return t < -2 ? Biomes.FROZEN_OCEAN : t > 22 ? Biomes.WARM_OCEAN : m < -2000 ? Biomes.DEEP_OCEAN : Biomes.OCEAN;
        if (m > 4500) return Biomes.FROZEN_PEAKS;
        if (t < -12) return Biomes.SNOWY_PLAINS;
        if (m > 3000) return Biomes.STONY_PEAKS;
        if (m < 10) return Biomes.BEACH;
        double w = p.moisture(x, z);
        if (p.isGaia()) { // trust the satellite photo for what actually grows there
            switch (EarthColors.cover(p.u(x), p.v(z))) {
                case ICE: return Biomes.SNOWY_PLAINS;
                case DESERT: return Biomes.DESERT;
                case DRY: return t > 18 ? Biomes.SAVANNA : Biomes.PLAINS;
                case GRASS: return t > 18 ? Biomes.SAVANNA : Biomes.PLAINS;
                case FOREST: return t > 21 ? Biomes.JUNGLE : t < 8 ? Biomes.TAIGA : Biomes.FOREST;
                default: break; // coast pixel that looks like water: use the climate
            }
        }
        if (t < 8) return Biomes.TAIGA;
        if (t < 20) return w > 0.4 ? Biomes.FOREST : Biomes.PLAINS;
        return w < 0.22 ? Biomes.DESERT : w < 0.6 ? Biomes.SAVANNA : Biomes.JUNGLE;
    }
}
