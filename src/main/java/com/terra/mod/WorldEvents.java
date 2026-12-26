package com.terra.mod;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.animal.WaterAnimal;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.entity.living.MobSpawnEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;

final class WorldEvents {
    /** Picks mild, low land for the world spawn, searching outward from the preferred point. */
    static void spawnOnLand(LevelEvent.CreateSpawnPosition e) {
        if (!(e.getLevel() instanceof ServerLevel level)
                || !(level.getChunkSource().getGenerator() instanceof PlanetGenerator gen)) return;
        Planet p = Planet.get(gen.gaia);
        int width = p.widthBlocks(), x0 = 0, z0 = 0;
        if (gen.gaia) {
            x0 = (int) (TerraMod.SPAWN_LON.get() / 360 * width);
            z0 = (int) (-TerraMod.SPAWN_LAT.get() / 360 * width);
        }
        int step = Math.max(64, width / 1024);
        for (int i = 0; i < 40_000; i++) { // golden-angle spiral
            double r = step * Math.sqrt(i), a = i * 2.39996;
            int x = x0 + (int) (r * Math.cos(a)), z = z0 + (int) (r * Math.sin(a));
            double m = p.meters(x, z);
            if (m < 15 || m > 900) continue;
            double t = p.temperatureAt(x, z, m);
            if (t < 5 || t > 25) continue;
            e.getSettings().setSpawn(new BlockPos(x, p.surfaceAt(m) + 1, z), 0);
            e.setCanceled(true);
            return;
        }
    }

    /** Real deep water is nearly empty: block 97% of fish, squid and dolphin spawns below 200 m. */
    static void quietDeep(MobSpawnEvent.PositionCheck e) {
        if (e.getSpawnType() == MobSpawnType.NATURAL && e.getY() < Planet.SEA - 20
                && e.getEntity() instanceof WaterAnimal
                && e.getLevel().getLevel().getChunkSource().getGenerator() instanceof PlanetGenerator
                && e.getLevel().getRandom().nextInt(100) >= 3)
            e.setResult(Event.Result.DENY);
    }

    /** Rain follows cloud systems that drift with the wind, separately for each player. Visual only. */
    static void moveRain(TickEvent.PlayerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !(e.player instanceof ServerPlayer player)
                || player.tickCount % 40 != 0 || player.level().dimension() != Level.OVERWORLD) return;
        ServerLevel level = player.serverLevel();
        if (!(level.getChunkSource().getGenerator() instanceof PlanetGenerator gen)) return;
        Planet p = Planet.get(gen.gaia);
        boolean rain = p.climate().raining(p.seed(), p.u(player.getX()), p.v(player.getZ()), level.getGameTime() / 20.0);
        player.connection.send(new ClientboundGameEventPacket(
                rain ? ClientboundGameEventPacket.START_RAINING : ClientboundGameEventPacket.STOP_RAINING, 0));
        player.connection.send(new ClientboundGameEventPacket(ClientboundGameEventPacket.RAIN_LEVEL_CHANGE, rain ? 1 : 0));
    }
}
