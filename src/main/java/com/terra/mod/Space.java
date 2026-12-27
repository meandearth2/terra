package com.terra.mod;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;

/** Server side of the Universe world: travel, gravity and the starting point. */
final class Space {
    private static final UUID GRAVITY = UUID.fromString("6f1f4c0e-7a52-4a3e-9d7b-1c2d3e4f5a6b");

    static boolean inUniverse(ServerLevel level) { return level.getChunkSource().getGenerator() instanceof UniverseGenerator; }

    static void travel(ServerPlayer p, int index) {
        if (p == null || index < -1 || index >= Universe.BODIES.size() || !inUniverse(p.serverLevel())) return;
        if (index == -1) { toSpace(p); return; }
        ServerLevel level = p.serverLevel();
        int x = index * Universe.SPACING;
        level.getChunk(x >> 4, 0);
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, 0);
        p.stopRiding();
        p.teleportTo(level, x + 0.5, y + 1, 0.5, 180, -30); // face the planet or sun in the sky
        p.fallDistance = 0;
        flight(p, false);
        Net.sendHere(p, index);
        Universe.Body b = Universe.BODIES.get(index);
        p.sendSystemMessage(Component.literal(b.name() + " (" + b.status() + "): " + b.note()));
    }

    /** An empty spot west of every planet patch. The client draws space around you while you are there. */
    private static final double SPACE_X = -50_000;

    static boolean inSpace(ServerPlayer p) { return inUniverse(p.serverLevel()) && p.getX() < -40_000; }

    static void toSpace(ServerPlayer p) {
        p.stopRiding();
        p.teleportTo(p.serverLevel(), SPACE_X + 0.5, 600, 0.5, p.getYRot(), p.getXRot());
        flight(p, true);
        Net.sendHere(p, -2);
    }

    private static void flight(ServerPlayer p, boolean space) {
        p.setNoGravity(space);
        p.setDeltaMovement(0, 0, 0);
        p.fallDistance = 0;
        if (space) {
            var a = p.getAbilities();
            a.mayfly = a.flying = a.invulnerable = true;
        } else p.gameMode.getGameModeForPlayer().updatePlayerAbilities(p.getAbilities());
        p.onUpdateAbilities();
    }

    /** The first time you join a Universe world, you start out in space. */
    static void login(PlayerEvent.PlayerLoggedInEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || !inUniverse(p.serverLevel())) return;
        var data = p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        if (!data.getBoolean("terraSpace") || inSpace(p)) toSpace(p);
        data.putBoolean("terraSpace", true);
        p.getPersistentData().put(Player.PERSISTED_NBT_TAG, data);
    }

    static void gravity(TickEvent.PlayerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !(e.player instanceof ServerPlayer p) || p.tickCount % 20 != 0) return;
        AttributeInstance g = p.getAttribute(ForgeMod.ENTITY_GRAVITY.get());
        if (g == null) return;
        int body = inUniverse(p.serverLevel()) ? Universe.bodyAt(p.getBlockX(), p.getBlockZ()) : -1;
        double wanted = body < 0 || Universe.BODIES.get(body).kind() == Universe.Kind.STAR ? 1 : Universe.BODIES.get(body).gravity();
        g.removeModifier(GRAVITY);
        if (wanted != 1) g.addTransientModifier(new AttributeModifier(GRAVITY, "terra gravity", wanted - 1,
                AttributeModifier.Operation.MULTIPLY_TOTAL));
        if (inSpace(p)) {
            flight(p, true);
            Net.sendHere(p, -2);
        } else if (inUniverse(p.serverLevel())) {
            if (p.isNoGravity()) flight(p, false);
            Net.sendHere(p, body);
        } else Net.sendHere(p, -3);
    }

    static void spawnOnEarth(LevelEvent.CreateSpawnPosition e) {
        if (!(e.getLevel() instanceof ServerLevel level) || !inUniverse(level)) return;
        for (int i = 0; i < Universe.BODIES.size(); i++)
            if (Universe.BODIES.get(i).kind() == Universe.Kind.EARTH) {
                // Africa is at the middle of the Earth patch
                int x = i * Universe.SPACING + 200, z = -100;
                e.getSettings().setSpawn(new BlockPos(x, Universe.column(i, 200, z).top() + 2, z), 0);
                e.setCanceled(true);
                return;
            }
    }
}
