package com.mars.serversidehorror;

import java.util.ArrayList;
import java.util.List;
import java.util.Collections;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.ClipBlockStateContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Death-scene gaze and cleanup outlive the fight and, for witnesses, the victim's session. */
public final class Horde {
    private static final Set<Monster> lingering = Collections.newSetFromMap(new WeakHashMap<>());
    private static final List<AttackArrow> shots = new ArrayList<>();

    public static boolean lingering(Mob mob) { return lingering.contains(mob); }

    static void retire(Monster mob, UUID victim) {
        if (seen(mob, victim)) lingering.add(mob);
        else mob.discard();
    }

    static void shoot(Mob skeleton, ServerPlayer target) {
        shots.add(new AttackArrow(target, PlayerEvents.scans(target), skeleton.getEyePosition(), skeleton));
    }

    static void tick() {
        lingering.removeIf(mob -> {
            if (!mob.isAlive()) return true;
            if (seen(mob, null)) return false;
            mob.discard();
            return true;
        });
        shots.removeIf(shot -> {
            if (!shot.player.isAlive() || shot.player.hasDisconnected() || shot.player.level() != shot.level()
                    || !lingering(shot.shooter) || shot.finished()) {
                if (!shot.player.hasDisconnected()) shot.remove();
                return true;
            }
            return false;
        });
    }

    static void reset() {
        shots.clear();
        lingering.clear();
    }

    // PlayerList.remove still contains the departing player. A later login counts as a new witness.
    private static boolean seen(Monster mob, UUID victim) {
        var level = (ServerLevel)mob.level();
        for (var viewer : level.getServer().getPlayerList().getPlayers()) {
            if (viewer.level() != level || viewer.getUUID().equals(victim) || viewer.hasDisconnected()
                    || !viewer.isAlive() || viewer.distanceToSqr(mob) > 32 * 32) continue;
            if (!hidden(viewer, mob, PlayerEvents.scans(viewer))) return true;
        }
        return false;
    }

    private static boolean hidden(ServerPlayer viewer, Monster mob, ScanBudget scans) {
        var eye = viewer.getEyePosition();
        var box = mob.getBoundingBox();
        var center = box.getCenter();
        var offset = center.subtract(eye);
        if (viewer.getLookAngle().dot(offset) < -box.getSize()) return true;
        var level = viewer.level();
        var from = viewer.blockPosition();
        var to = mob.blockPosition();
        if (!scans.canTrace(5)
                || !CommonClass.loadedArea(level, Math.min(from.getX(), to.getX()) - 1, Math.min(from.getZ(), to.getZ()) - 1,
                        Math.max(from.getX(), to.getX()) + 1, Math.max(from.getZ(), to.getZ()) + 1)) return false;
        var side = new Vec3(offset.z, 0, -offset.x).normalize().scale(mob.getBbWidth() * .48);
        for (var point : List.of(mob.getEyePosition(), center, center.add(side), center.subtract(side),
                mob.position().add(0, .1, 0))) {
            scans.chargeRay();
            if (level.isBlockInLine(new ClipBlockStateContext(eye, point, BlockState::isSolidRender))
                    .getType() != HitResult.Type.BLOCK) return false;
        }
        return true;
    }

    // Ambient mobs only turn. Leave their targets, pathfinding and AI flags intact.
    static void face(Mob mob, Vec3 eyes) {
        var delta = eyes.subtract(mob.getEyePosition());
        float yaw = MimicRun.yaw(delta);
        float pitch = (float)-Math.toDegrees(Math.atan2(delta.y, delta.horizontalDistance()));
        mob.setYRot(Mth.approachDegrees(mob.getYRot(), yaw, 30));
        mob.setYBodyRot(mob.getYRot());
        mob.setYHeadRot(Mth.approachDegrees(mob.getYHeadRot(), yaw, 35));
        mob.setXRot(Mth.approachDegrees(mob.getXRot(), pitch, 25));
        mob.getLookControl().setLookAt(eyes.x, eyes.y, eyes.z, 35, 25);
    }

    // Measure the viewing area from the victim's position and the camera's horizontal heading.
    static boolean inView(Mob mob, Vec3 victim, Vec3 forward) {
        var offset = mob.position().subtract(victim);
        double depth = offset.dot(forward);
        double across = offset.x * forward.z - offset.z * forward.x;
        return depth >= 0 && depth <= 6 && Math.abs(across) < 3
                && mob.getBoundingBox().maxY > victim.y && mob.getY() < victim.y + 3;
    }

    public static boolean concealed(ServerPlayer viewer, Monster mob) {
        return MimicScene.concealed(viewer, mob);
    }

    // Lock out wandering and face the double. Only survivors in front need to move.
    static final class Gaze extends Goal {
        private static final int RETREAT_TICKS = 16;
        private final Monster mob;
        private final Vec3 victim, forward, retreat;
        private Vec3 eyes;
        private boolean moving;
        private int age;

        Gaze(Monster mob, Vec3 victim, Vec3 forward, Vec3 eyes) {
            this.mob = mob;
            this.eyes = eyes;
            this.victim = victim;
            this.forward = forward;
            var side = new Vec3(forward.z, 0, -forward.x);
            double across = mob.position().subtract(victim).dot(side);
            retreat = side.scale(Math.copySign(.28, across)).add(forward.scale(.06));
            setFlags(java.util.EnumSet.of(Flag.MOVE, Flag.LOOK));
            mob.getGoalSelector().addGoal(1, this);
        }

        @Override public boolean canUse() { return true; }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void start() { mob.getNavigation().stop(); }
        @Override public void tick() {
            face(mob, eyes);
            mob.setXxa(0);
            mob.setZza(0);
            if (age >= RETREAT_TICKS || !inView(mob, victim, forward) || !canStep()) {
                stop();
                return;
            }
            // Travel still applies gravity and collisions. Sidestep independently of the head turn.
            mob.setDeltaMovement(retreat.x, mob.getDeltaMovement().y, retreat.z);
            moving = true;
        }

        private boolean canStep() {
            var level = (ServerLevel)mob.level();
            if (!mob.onGround()) return false;
            var step = retreat.scale(2);
            var pos = BlockPos.containing(mob.position().add(step));
            var box = mob.getBoundingBox().expandTowards(step);
            return CommonClass.loadedArea(level, Mth.floor(box.minX), Mth.floor(box.minZ),
                    Mth.floor(box.maxX), Mth.floor(box.maxZ)) && level.getWorldBorder().isWithinBounds(box)
                    && MimicScene.floor(level, pos.below()) && level.getFluidState(pos).isEmpty()
                    && level.noCollision(mob, box);
        }

        @Override public void stop() {
            if (moving) mob.setDeltaMovement(0, mob.getDeltaMovement().y, 0);
            moving = false;
        }

        boolean steppingAside(Monster other) {
            return mob == other && age < RETREAT_TICKS && canStep();
        }

        void follow(Vec3 position, int age) {
            this.age = age;
            eyes = position;
            if (mob.isAlive()) face(mob, eyes);
        }
        void detach() { mob.getGoalSelector().removeGoal(this); }
    }

}
