package com.mars.serversidehorror;

import java.util.List;
import java.util.function.Function;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

/** A single private bow shot, with a visible shooter when the terrain permits. */
final class Archer extends Encounter {
    private static final SessionKey<Archer> KEY = new SessionKey<>(Archer::new);
    private static final int MAX_SHOT_TICKS = 300;
    private List<Mob> neighbors = List.of();
    private Function<EventRun, AttackLookout> search;
    private AttackLookout lookout;
    private AttackArrow shot;
    private MobEffectInstance poison;
    private int duration;
    private boolean fired;
    private int elapsed;

    private Archer(ServerPlayer player) { super(player); }

    static boolean request(EventRun run, Function<EventRun, AttackLookout> search) {
        if (!ready(run)) return false;
        var part = KEY.of(run.player);
        part.run = run;
        part.search = search;
        return run.start();
    }

    private Vec3 fallback() {
        var eye = player.getEyePosition();
        var center = player.getBoundingBox().getCenter();
        int first = run.random.nextInt(8);
        for (int distance : new int[]{10, 6, 3}) for (int i = 0; i < 8; i++) {
            var direction = Vec3.directionFromRotation(0, player.getYRot() + (first + i) * 45);
            var from = eye.add(direction.scale(distance));
            if (AttackArrow.clear(run, from, center)) return from;
        }
        return null;
    }

    private void watchArcher() {
        var eyes = lookout.eyes();
        if (elapsed % 5 == 1) {
            neighbors = player.level().getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(32),
                    m -> m.isAlive() && m.distanceToSqr(player) <= 32 * 32);
        }
        for (var mob : neighbors)
            if (mob.isAlive() && mob.level() == player.level()) Horde.face(mob, eyes);
    }

    private void dismissLookout(boolean connected) {
        neighbors = List.of();
        if (connected && lookout != null) lookout.remove();
        lookout = null;
    }

    private void dismissShot(boolean connected) {
        if (shot != null) {
            if (connected) shot.remove();
            shot = null;
        }
    }

    @Override void advance(boolean low) {
        if (search != null) {
            if (++elapsed < 12) return;
            lookout = search.apply(run);
            search = null;
            elapsed = 0;
        }
        if (++elapsed > MAX_SHOT_TICKS) { finish(); return; }
        if (lookout != null) {
            if (lookout.expired() || elapsed >= 220) dismissLookout(true);
            else watchArcher();
        }
        if (fired && low && lookout == null && shot == null) {
            if (mimicDue()) clearPoison();
            tryMimic();
            return;
        }
        if (!fired) {
            Vec3 from = lookout == null ? fallback() : lookout.firingPoint();
            // A visible archer releases on cue even if the player just ducked behind cover.
            // The projectile tests each segment. The invisible fallback already checks its origin.
            if (from != null) {
                if (lookout != null) {
                    lookout.releaseBow();
                    elapsed = 0; // Leave time for discovery and escape even after a delayed shot.
                }
                shot = new AttackArrow(run, from, null);
                fired = true;
                return;
            }
            if (lookout == null && elapsed > 20) finish();
            return;
        }
        if (shot != null && shot.finished()) {
            poison = shot.poison();
            if (poison != null) duration = poison.getDuration();
            dismissShot(true);
        }
        if (shot == null && lookout == null && (poison == null || poison != player.getEffect(MobEffects.POISON))
                && !low) finish();
    }

    // Never carry this attack's poison into the saved return or clear another source's effect.
    private void clearPoison() {
        if (poison != null && player.getEffect(MobEffects.POISON) == poison && poison.getAmplifier() == 1
                && poison.getDuration() <= duration) player.removeEffect(MobEffects.POISON);
        poison = null;
    }

    @Override void stop(boolean connected) {
        clearPoison();
        dismissShot(connected);
        dismissLookout(connected);
        search = null;
        elapsed = 0;
        fired = false;
        super.stop(connected);
    }
}
