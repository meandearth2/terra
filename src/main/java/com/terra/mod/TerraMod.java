package com.terra.mod;

import com.mojang.serialization.Codec;
import net.minecraft.core.registries.Registries;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

@Mod("terra")
public class TerraMod {
    public static final ForgeConfigSpec CONFIG;
    public static final ForgeConfigSpec.IntValue MILLION_YEARS;
    public static final ForgeConfigSpec.IntValue GAIA_BLOCKS_PER_PIXEL, SEA_VALUE, OCEAN_PERCENT;
    public static final ForgeConfigSpec.DoubleValue SPAWN_LAT, SPAWN_LON;
    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        MILLION_YEARS = b.comment("Million years of tectonics for Realistic worlds. Don't change after creating a world.")
                .defineInRange("millionYears", 500, 10, 5000);
        GAIA_BLOCKS_PER_PIXEL = b.comment("Gaia size. 928 with a 43200 px map is about 1 block = 1 m.")
                .defineInRange("gaiaPixelBlocks", 928, 1, 928);
        SEA_VALUE = b.comment("Raw pixel value of sea level in an unsigned heightmap. -1 = detect.")
                .defineInRange("earthSeaValue", -1, -1, 65535);
        SPAWN_LAT = b.comment("Where a Gaia world starts.").defineInRange("gaiaSpawnLatitude", 40.0, -80, 80);
        SPAWN_LON = b.defineInRange("gaiaSpawnLongitude", -100.0, -180, 180);
        OCEAN_PERCENT = b.comment("Ocean share of Realistic planets. -1 = random for each seed (Earth is 71).")
                .defineInRange("oceanPercent", -1, -1, 95);
        CONFIG = b.build();
    }

    private static final DeferredRegister<Codec<? extends ChunkGenerator>> GENERATORS =
            DeferredRegister.create(Registries.CHUNK_GENERATOR, "terra");
    private static final DeferredRegister<Codec<? extends BiomeSource>> SOURCES =
            DeferredRegister.create(Registries.BIOME_SOURCE, "terra");
    static final RegistryObject<Codec<PlanetGenerator>> GEN = GENERATORS.register("planet", () -> PlanetGenerator.CODEC);
    static final RegistryObject<Codec<UniverseGenerator>> UNIVERSE = GENERATORS.register("universe", () -> UniverseGenerator.CODEC);
    static final RegistryObject<Codec<ClimateBiomes>> BIOMES = SOURCES.register("climate", () -> ClimateBiomes.CODEC);

    @SuppressWarnings("removal")
    public TerraMod() {
        var bus = FMLJavaModLoadingContext.get().getModEventBus();
        GENERATORS.register(bus);
        SOURCES.register(bus);
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, CONFIG);
        Net.register();
        var textures = net.minecraftforge.fml.loading.FMLPaths.CONFIGDIR.get().resolve("terra/textures");
        try {
            java.nio.file.Files.createDirectories(textures); // so there is somewhere to drop them
        } catch (java.io.IOException e) {
            e.printStackTrace();
        }
        Universe.setTextureDir(textures);
        MinecraftForge.EVENT_BUS.addListener((ServerAboutToStartEvent e) ->
                Planet.reset(e.getServer().getWorldData().worldGenOptions().seed()));
        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (Planet.gaiaMissing) e.getEntity().sendSystemMessage(
                    Component.literal("Terra: could not load the heightmap in config/terra, so Gaia is all ocean."));
        });
        MinecraftForge.EVENT_BUS.addListener(WorldEvents::spawnOnLand);
        MinecraftForge.EVENT_BUS.addListener(Space::spawnOnEarth);
        MinecraftForge.EVENT_BUS.addListener(Space::gravity);
        MinecraftForge.EVENT_BUS.addListener(Space::login);
        MinecraftForge.EVENT_BUS.addListener((RegisterCommandsEvent e) -> e.getDispatcher().register(
                Commands.literal("space").executes(c -> {
                    var player = c.getSource().getPlayerOrException();
                    if (Space.inSpace(player)) Net.sendOpenSpace(player);
                    else if (Space.inUniverse(player.serverLevel())) Space.toSpace(player);
                    else player.sendSystemMessage(Component.literal("/space only works in a Universe world."));
                    return 1;
                })));
        MinecraftForge.EVENT_BUS.addListener(WorldEvents::moveRain);
        MinecraftForge.EVENT_BUS.addListener(WorldEvents::quietDeep);
        MinecraftForge.EVENT_BUS.addListener((RegisterCommandsEvent e) -> {
            e.getDispatcher().register(Commands.literal("peak").requires(s -> s.hasPermission(2))
                    .executes(c -> Net.extreme(c.getSource().getPlayerOrException(), 1)));
            for (Cities.Site site : Cities.SITES)
                e.getDispatcher().register(Commands.literal("goto").requires(s -> s.hasPermission(2))
                        .then(Commands.literal(site.name())
                                .executes(c -> Net.visit(c.getSource().getPlayerOrException(), site))));
            e.getDispatcher().register(Commands.literal("deep").requires(s -> s.hasPermission(2))
                    .executes(c -> Net.extreme(c.getSource().getPlayerOrException(), -1)));
        });
        MinecraftForge.EVENT_BUS.addListener((RegisterCommandsEvent e) -> e.getDispatcher().register(
                Commands.literal("map").executes(c -> {
                    Net.sendMap(c.getSource().getPlayerOrException());
                    return 1;
                })));
    }
}
