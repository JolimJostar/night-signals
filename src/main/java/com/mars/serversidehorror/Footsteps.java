package com.mars.serversidehorror;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;

import static com.mars.serversidehorror.CommonClass.random;

/** One server-thread sequence per player. Only the walk uses a fixed path. */
public final class Footsteps {
    private static final Map<UUID, Footsteps> active = new HashMap<>();
    private static final int WALK_INTERVAL = 8;
    private static final double SPRINT_SPEED = 5.612; // blocks per second, level ground
    private final ServerPlayer player;
    private final ServerLevel level;
    private final ArrayDeque<BlockPos> walk = new ArrayDeque<>();
    private final int pause = 100 + random.nextInt(101);
    private int tick, next, sprintStart, stride;

    private Footsteps(ServerPlayer player) {
        this.player = player;
        level = player.level();
    }

    public static void tick() { active.values().removeIf(Footsteps::advance); }
    public static void stop(ServerPlayer player) { active.remove(player.getUUID()); }
    public static void stop() { active.clear(); }
    public static boolean busy(ServerPlayer player) { return active.containsKey(player.getUUID()); }

    public static boolean start(ServerPlayer player, boolean behind) {
        if (busy(player) || !player.isAlive() || player.hasDisconnected()) return false;
        var event = new Footsteps(player);
        var origin = player.blockPosition();
        if (behind) {
            var direction = player.getDirection().getOpposite();
            for (int i = 7; i > 0; i--) event.addFloor(origin.relative(direction, i));
            if (event.walk.isEmpty()) event.addFloor(origin);
        } else {
            // Keep random bearings. Reject walks that are too short or entirely distant.
            for (int attempt=0;attempt<48 && event.walk.isEmpty();attempt++) {
                var pos = origin.offset(random.nextInt(21)-10,0,random.nextInt(21)-10);
                var direction = Direction.Plane.HORIZONTAL.getRandomDirection(random);
                int length = 4 + random.nextInt(6);
                int audible = 0;
                for (int i=0;i<length;i++,pos=pos.relative(direction)) {
                    var floor = event.ground(pos);
                    if (pos.distSqr(origin)<4 || floor==null) break;
                    event.walk.add(pos);
                    if (player.distanceToSqr(pos.getX()+0.5,floor.getY()+1,pos.getZ()+0.5)<=64) audible++;
                }
                if (event.walk.size()<4 || audible<2) event.walk.clear();
            }
        }
        if (event.walk.isEmpty()) return false;
        active.put(player.getUUID(), event);
        return true;
    }

    static void sprintBehind(ServerPlayer player) {
        if (busy(player)) return;
        var event = new Footsteps(player);
        event.sprintStart = 1;
        active.put(player.getUUID(), event);
    }

    private boolean addFloor(BlockPos column) {
        if (ground(column) == null) return false;
        walk.add(column);
        return true;
    }

    private BlockPos ground(BlockPos column) { return ground(player,column); }

    static BlockPos ground(ServerPlayer player, BlockPos column) {
        var level = player.level();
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
                SoundSource.BLOCKS, sound.getVolume() * (sprint ? 1.50f : 1.35f), pitch);
    }

    private boolean advance() {
        if (!player.isAlive() || player.hasDisconnected() || player.level() != level) return true;
        int now = tick++;
        if (now < next) return false;
        // Check the surface again in case a block changed during the walk.
        while (!walk.isEmpty()) {
            var floor = ground(walk.removeFirst());
            if (floor == null) continue;
            play(floor, floor.getX() + 0.5, floor.getZ() + 0.5, false);
            sprintStart = now + pause;
            next = walk.isEmpty() ? sprintStart : now + WALK_INTERVAL;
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
