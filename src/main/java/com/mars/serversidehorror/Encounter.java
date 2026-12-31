package com.mars.serversidehorror;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.effect.MobEffects;

/** Shared survival checks and the continuous low-health clock. Each event owns its own session. */
abstract class Encounter extends SessionPart {
    final ServerPlayer player;
    EventRun run;
    private int lowTicks, retryTicks, nextProbe;

    Encounter(ServerPlayer player) { this.player = player; }

    static float health(ServerPlayer p) { return p.getHealth() + p.getAbsorptionAmount(); }

    private static boolean eligible(ServerPlayer p) {
        return TravelSafety.ready(p) && !p.isSpectator() && !p.getAbilities().instabuild && !p.isInvulnerable()
                && !p.wonGame && !p.isChangingDimension() && !p.isFallFlying()
                && p.level().getDifficulty() != Difficulty.PEACEFUL;
    }

    static boolean ready(EventRun run) {
        var p = run.player;
        if (!eligible(p) || !p.onGround() || p.isOnFire() || p.isInWater() || p.getHealth() <= 10
                || p.hasEffect(MobEffects.POISON) || !ScanBudget.radius(0, 16))
            return run.fail(Text.pick("Stand on dry ground with more than five hearts outside Peaceful.",
                    "Нужно больше пяти сердец, сухая земля и сложность выше мирной."));
        return true;
    }

    final void finish() {
        var current = run;
        stop(true);
        current.complete();
    }

    @Override final void tick() {
        if (run == null) return;
        if (!run.valid() || !eligible(player)) {
            run.cancel("Encounter interrupted.");
            stop(true);
            return;
        }
        // The first low sample starts the clock, then wait 60 full ticks.
        if (health(player) <= 6) lowTicks++;
        else resetClock();
        advance(lowTicks != 0);
    }

    abstract void advance(boolean low);

    final boolean mimicDue() { return lowTicks > 60; }

    final void tryMimic() {
        if (!mimicDue()) return;
        if (++retryTicks > 100) { finish(); return; }
        // A landing between jumps may last just one tick. Throttle terrain probes,
        // not the check for landing or lowering a shield.
        if (!player.onGround() || player.isUsingItem() || retryTicks < nextProbe) return;
        nextProbe = retryTicks + 5;
        if (MimicScene.begin(run)) stop(true);
    }

    private void resetClock() {
        lowTicks = retryTicks = nextProbe = 0;
    }

    @Override void stop(boolean connected) {
        run = null;
        resetClock();
    }
}
