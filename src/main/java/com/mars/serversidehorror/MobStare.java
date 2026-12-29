package com.mars.serversidehorror;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.phys.Vec3;

/** A single server-side encounter owns each real mob until the group releases it. */
public final class MobStare extends SessionPart {
    static final SessionKey<MobStare> KEY = new SessionKey<>(MobStare::new);
    // Server thread only. Never write NoAI or Silent to entity data, even across a save or unload.
    private static final Map<Mob, MobStare> owners = new IdentityHashMap<>();
    private final ServerPlayer player;
    private List<Mob> group = List.of();
    private EventRun run;
    private int remaining, gazeTicks;
    private Vec3 gazeTarget;

    private MobStare(ServerPlayer player) { this.player = player; }

    static boolean request(EventRun run) { return request(run, false); }

    static boolean request(EventRun run, boolean forceGaze) {
        var player = run.player;
        var stare = KEY.of(player);
        if (stare.run != null) return run.fail("The Stare is already active.");
        var options = run.id.options(Tuning.Stare.class);
        int radius = options.radius();
        var nearby = player.level().getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(radius),
                mob -> mob.distanceToSqr(player) <= radius * radius && eligible(mob) && !owners.containsKey(mob));
        if (nearby.size() < options.minMobs())
            return run.fail(Text.pick(
                    "The Stare needs at least " + options.minMobs() + " available mobs within " + radius + " blocks.",
                    "Для события «Взгляд» не хватает мобов. Минимум в радиусе " + radius + " блоков: " + options.minMobs() + "."));

        stare.run = run;
        stare.remaining = options.duration().roll(run.random::nextInt);
        stare.gazeTicks = (forceGaze || run.random.nextInt(100) < options.followingGazePercent())
                ? Math.min(100, stare.remaining / 2) : 0;
        stare.group = nearby;
        for (var mob : nearby) owners.put(mob, stare);
        return run.start();
    }

    private static boolean eligible(Mob mob) {
        if (!mob.isAlive() || mob.isNoAi() || mob.isPassenger() || mob.isVehicle() || mob.isSleeping()) return false;
        if (mob.getType() == EntityTypes.ENDER_DRAGON || mob.getType() == EntityTypes.WITHER
                || mob.getType() == EntityTypes.WARDEN) return false;
        return !(mob instanceof Creeper creeper) || !creeper.isIgnited() && creeper.getSwellDir() <= 0
                && creeper.getSwelling(1) <= 0;
    }

    public static boolean participating(Mob mob) {
        return !mob.level().isClientSide() && owners.containsKey(mob);
    }

    /** Called in place of the AI step. Damage, death, gravity and the rest of the entity tick still run. */
    public static boolean hold(Mob mob) {
        var stare = owners.get(mob);
        if (stare == null) return false;
        mob.setJumping(false);
        mob.setXxa(0);
        mob.setYya(0);
        mob.setZza(0);
        mob.setDeltaMovement(0, Math.min(0, mob.getDeltaMovement().y), 0);
        boolean following = stare.gazeTarget != null;
        Vec3 target = following ? stare.gazeTarget : stare.player.getEyePosition();
        Vec3 delta = target.subtract(mob.getEyePosition());
        float yaw = (float)Math.toDegrees(Math.atan2(-delta.x, delta.z));
        float pitch = (float)-Math.toDegrees(Math.atan2(delta.y, delta.horizontalDistance()));
        mob.setYHeadRot(Mth.approachDegrees(mob.getYHeadRot(), yaw, following ? 20 : 25));
        mob.setYRot(Mth.approachDegrees(mob.getYRot(), yaw, following ? 7 : 25));
        mob.yBodyRot = mob.getYRot();
        mob.setXRot(Mth.approachDegrees(mob.getXRot(), pitch, 15));
        return true;
    }

    @Override void tick() {
        if (run == null) return;
        if (!run.valid()) {
            release();
            return;
        }
        // Only admission needs a minimum group. A fatal hit frees that mob, never the others.
        group.removeIf(mob -> {
            if (mob.level() == player.level() && eligible(mob)) return false;
            owners.remove(mob, this);
            return true;
        });
        if (--remaining == 0) {
            var finished = run;
            release();
            finished.complete();
        } else if (remaining == gazeTicks) {
            // Freeze one point past a shoulder, even if the player turns to investigate.
            float side = run.random.nextBoolean() ? 115 : -115;
            gazeTarget = player.getEyePosition().add(Vec3.directionFromRotation(0, player.getYRot() + side).scale(9));
        }
    }

    // Only the first tick of the ending may request a destination. A missed
    // opportunity keeps the original empty point without extending the stare.
    int gazeWindow() {
        return run != null && !group.isEmpty() && remaining == gazeTicks ? remaining : 0;
    }

    void aimAt(Vec3 point) {
        if (gazeTarget != null && point != null) gazeTarget = point;
    }

    private void release() {
        for (var mob : group) owners.remove(mob, this);
        group = List.of();
        gazeTarget = null;
        run = null;
    }

    @Override void stop(boolean connected) { release(); }
}
