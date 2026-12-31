package com.mars.serversidehorror;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.List;
import java.util.function.Function;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.phys.Vec3;

/** One personal run owns the fight, optional lookout, arrow and any staged death. */
final class StagedAttack extends SessionPart {
    private static final SessionKey<StagedAttack> KEY = new SessionKey<>(StagedAttack::new);
    private static final int LOW_HEALTH_TICKS = 60;
    private final ServerPlayer player;
    private EventRun run;
    private ScanBudget scans;
    private AttackWave wave;
    private List<Monster> survivors = List.of();
    private final List<AttackWave.Gaze> gazes = new ArrayList<>();
    private final Map<Monster, Integer> fading = new IdentityHashMap<>();
    private List<Mob> neighbors = List.of();
    private boolean opening;
    private Function<EventRun, AttackLookout> search;
    private AttackLookout lookout;
    private AttackArrow shot;
    private MobEffectInstance poison;
    private int duration;
    private boolean fired;
    private int elapsed, retry, lowTicks;

    private StagedAttack(ServerPlayer player) { this.player = player; }

    static float health(ServerPlayer p) { return p.getHealth() + p.getAbsorptionAmount(); }

    private static boolean eligible(ServerPlayer p) {
        return TravelSafety.ready(p) && !p.isSpectator() && !p.getAbilities().instabuild && !p.isInvulnerable()
                && !p.wonGame && !p.isChangingDimension() && !p.isFallFlying()
                && p.level().getDifficulty() != Difficulty.PEACEFUL;
    }

    static boolean request(EventRun run, Function<EventRun, AttackLookout> search) {
        var p = run.player;
        if (!eligible(p) || !p.onGround() || p.isOnFire() || p.isInWater() || p.getHealth() <= 10
                || p.hasEffect(MobEffects.POISON) || !ScanBudget.radius(0, 16))
            return run.fail(Text.pick("Stand on dry ground with more than five hearts outside Peaceful.",
                    "Нужно больше пяти сердец, сухая земля и сложность выше мирной."));
        var wave = new AttackWave(run);
        if (!wave.spawn()) return run.fail(Text.pick("Find darkness or nearby monsters with space behind or beside you.",
                "Нужна темнота или монстры поблизости и свободное место сзади или сбоку."));
        var part = KEY.of(p);
        part.wave = wave;
        part.opening = true;
        part.run = run;
        part.scans = run.scans;
        part.search = search;
        run.start();
        wave.engage();
        return true;
    }

    static void ceaseFire(ServerPlayer p) {
        var part = KEY.find(p);
        if (part != null && part.opening) part.wave.ceaseFire();
    }

    static void show(ServerPlayer p, Entity entity) {
        p.connection.send(new ClientboundAddEntityPacket(entity.getId(), entity.getUUID(), entity.getX(),
                entity.getY(), entity.getZ(), entity.getXRot(), entity.getYRot(), entity.getType(), 0,
                entity.getDeltaMovement(), entity.getYHeadRot()));
        var data = entity.getEntityData().getNonDefaultValues();
        if (data != null) p.connection.send(new ClientboundSetEntityDataPacket(entity.getId(), data));
    }

    static boolean damage(ServerPlayer p, DamageSource source, float power, float floor) {
        float available = health(p) - floor;
        if (available <= .1f || p.damageCooldownTime > 10) return false;
        if (p.level().getDifficulty() == Difficulty.HARD) available /= 1.5f;
        // Vanilla handles blocking, protection, armor wear, absorption and hurt immunity.
        return p.hurtServer(p.level(), source, Math.min(power, available));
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
                    m -> m.isAlive() && m.distanceToSqr(player) <= 32 * 32 && !wave.owns(m));
        }
        for (var mob : neighbors)
            if (mob.isAlive() && mob.level() == player.level()) AttackWave.face(mob, eyes);
        for (var mob : survivors)
            if (mob.isAlive() && mob.level() == player.level()) gazes.add(new AttackWave.Gaze(mob, eyes));
        survivors = List.of();
        for (var gaze : gazes) gaze.follow(eyes);
    }

    private void dismissLookout(boolean connected) {
        gazes.forEach(AttackWave.Gaze::detach);
        gazes.clear();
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

    private void finish() {
        var current = run;
        reset(true);
        current.complete();
    }

    @Override void tick() {
        if (!fading.isEmpty()) AttackWave.fade(player, fading, scans);
        if (run == null) return;
        if (!run.valid() || !eligible(player)) {
            run.cancel("Encounter interrupted.");
            stop(true);
            return;
        }
        // The first low sample starts the clock. Only a full three seconds later can the scene start.
        if (health(player) <= 6) lowTicks++;
        else lowTicks = retry = 0;
        if (opening) {
            if (!wave.done()) return;
            survivors = wave.release(true);
            opening = false;
            elapsed = 0;
        } else if (wave.pursuing() && wave.done()) wave.release(true);
        if (search != null && lowTicks == 0) {
            // Let any final damage immunity expire before the archer draws.
            if (++elapsed < 12) return;
            lookout = search.apply(run);
            search = null;
            elapsed = 0;
        }
        if (search == null) elapsed++;
        if (lookout != null) {
            boolean gone = lookout.expired();
            if (gone || elapsed >= 220) {
                dismissLookout(true);
                wave.resume(fading);
            } else watchArcher();
        }
        if (lowTicks > LOW_HEALTH_TICKS && lookout == null) {
            dismissShot(true);
            clearPoison();
            // Landing after knockback, putting down a shield and reaching safe ground may take time.
            if (++retry > 100) { finish(); return; }
            if ((retry - 1) % 5 == 0 && MimicScene.begin(run)) stop(true);
            return;
        }
        if (!fired) {
            // Do not start an extra shot while the victim is already at the kill threshold.
            if (lowTicks > 0 && lookout == null) return;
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
        if (!wave.pursuing() && shot == null && lookout == null && (poison == null || poison != player.getEffect(MobEffects.POISON))
                && health(player) > 6) finish();
        else if (elapsed > 300 && !wave.pursuing() && lowTicks == 0) finish();
    }

    // Never carry this attack's poison into the saved return or clear another source's effect.
    private void clearPoison() {
        if (poison != null && player.getEffect(MobEffects.POISON) == poison && poison.getAmplifier() == 1
                && poison.getDuration() <= duration) player.removeEffect(MobEffects.POISON);
        poison = null;
    }

    @Override void stop(boolean connected) {
        fading.clear();
        reset(connected);
    }

    private void reset(boolean connected) {
        clearPoison();
        if (wave != null) wave.release(connected);
        dismissShot(connected);
        dismissLookout(connected);
        survivors = List.of();
        opening = false;
        wave = null;
        run = null;
        search = null;
        elapsed = retry = lowTicks = 0;
        fired = false;
    }
}
