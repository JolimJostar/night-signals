package com.mars.serversidehorror;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;

import static com.mars.serversidehorror.CommonClass.random;

/** One server-thread sequence per player. Only the walk keeps its initial heading. */
public final class Footsteps {
    private static final Map<UUID, Footsteps> active = new HashMap<>();
    private static final int WALK_INTERVAL = 8;
    private static final double SPRINT_SPEED = 5.612; // blocks per second, level ground
    private final ServerPlayer player;
    private final ServerLevel level;
    private final double behindX, behindZ;
    private final int crossing = random.nextBoolean() ? 1 : -1;
    private int walkStep;
    private final int pause = 100 + random.nextInt(101);
    private int tick, next, sprintStart, stride;

    private Footsteps(ServerPlayer player) {
        this.player = player;
        level = player.level();
        double yaw = Math.toRadians(player.getYRot());
        behindX = Math.sin(yaw);
        behindZ = -Math.cos(yaw);
    }

    public static void tick() { active.values().removeIf(Footsteps::advance); }
    public static void stop(ServerPlayer player) { active.remove(player.getUUID()); }
    public static void stop() { active.clear(); }
    public static boolean busy(ServerPlayer player) { return active.containsKey(player.getUUID()); }

    public static boolean start(ServerPlayer player) {
        if (busy(player) || !player.isAlive() || player.hasDisconnected()) return false;
        var event = new Footsteps(player);
        if (event.nextWalkSound() == null) return false;
        active.put(player.getUUID(), event);
        return true;
    }

    private record Step(BlockPos floor, double x, double z) {}

    // Follow translation, but let the listener turn to face the passing sound.
    // Prefer a two-block offset. Try a closer line if the path crosses a ledge.
    private Step nextWalkSound() {
        while (walkStep < 7) {
            int across = crossing * (walkStep - 3);
            for (int back = 2; back >= 1; back--) {
                double x = player.getX() + back * behindX - across * behindZ;
                double z = player.getZ() + back * behindZ + across * behindX;
                var floor = ground(BlockPos.containing(x, player.getY(), z));
                if (floor != null) return new Step(floor, x, z);
            }
            walkStep++;
        }
        // A player on a one-block platform can still hear a single opening step.
        if (sprintStart == 0) {
            var floor = ground(player.blockPosition());
            if (floor != null) return new Step(floor, player.getX(), player.getZ());
        }
        return null;
    }

    private BlockPos ground(BlockPos column) {
        if (!level.isLoaded(column)) return null;
        for (int dy = 2; dy >= -6; dy--) {
            var pos = column.above(dy);
            var state = level.getBlockState(pos);
            if (!state.isAir() && !state.getCollisionShape(level, pos).isEmpty()) return pos;
        }
        return null;
    }

    private void play(BlockPos floor, double x, double z, boolean sprint) {
        var sound = level.getBlockState(floor).getSoundType();
        float pitch = sound.getPitch() * (sprint ? 0.94f + random.nextFloat() * 0.12f : 1f);
        // Presence Footsteps filters player-channel steps when they match the floor.
        // Both phases are phantom sounds, with no player entity to generate replacements.
        PlayerEvents.sound(player, x, floor.getY() + 1, z, sound.getStepSound(),
                SoundSource.BLOCKS, sound.getVolume() * 1.35f, pitch);
    }

    private boolean advance() {
        if (!player.isAlive() || player.hasDisconnected() || player.level() != level) return true;
        int now = tick++;
        if (now < next) return false;
        var step = nextWalkSound();
        if (step != null) {
            play(step.floor(), step.x(), step.z(), false);
            walkStep++;
            sprintStart = now + pause;
            next = walkStep >= 7 ? sprintStart : now + WALK_INTERVAL;
            return false;
        }
        if (sprintStart == 0) return true; // all of the ground disappeared
        if (now < sprintStart) {
            next = sprintStart;
            return false;
        }

        double yaw = Math.toRadians(player.getYRot());
        double distance = 8 - stride;
        double x = player.getX() + Math.sin(yaw) * distance;
        double z = player.getZ() - Math.cos(yaw) * distance;
        var floor = ground(BlockPos.containing(x, player.getY(), z));
        if (floor != null) play(floor, x, z, true);
        if (++stride == 6) return true;
        // Round cumulative travel time, avoiding drift from rounding each block separately.
        next = sprintStart + (int)Math.round(stride * 20 / SPRINT_SPEED);
        return false;
    }
}
