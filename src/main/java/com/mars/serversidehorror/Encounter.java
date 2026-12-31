package com.mars.serversidehorror;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;

/** Shared survival checks and the continuous low-health clock. Each event owns its own session. */
abstract class Encounter extends SessionPart {
    final ServerPlayer player;
    EventRun run;
    private int lowTicks, nextProbe;

    Encounter(ServerPlayer player) { this.player = player; }

    static float health(ServerPlayer p) { return p.getHealth() + p.getAbsorptionAmount(); }

    private static boolean eligible(ServerPlayer p) {
        return TravelSafety.ready(p) && !p.isSpectator() && !p.getAbilities().instabuild && !p.isInvulnerable()
                && !p.wonGame && !p.isChangingDimension() && !p.isFallFlying()
                && p.level().getDifficulty() != Difficulty.PEACEFUL;
    }

    static boolean ready(EventRun run) {
        var p = run.player;
        if (!eligible(p) || !ScanBudget.radius(0, 16))
            return run.fail(Text.pick("Attack unavailable for this player, difficulty or search limit.",
                    "Атака недоступна для этого игрока, уровня сложности или радиуса поиска."));
        if (!MimicReturn.clearOfLava(run))
            return run.fail(Text.pick("Move away from lava or wait for the area to load.",
                    "Отойдите от лавы или дождитесь загрузки местности."));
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
        // Check brief landings every tick. Only the encounter decides when pursuit ends.
        if (!player.onGround() || player.isUsingItem() || lowTicks < nextProbe) return;
        nextProbe = lowTicks + 5;
        if (MimicScene.begin(run, MimicReturn.Footing.ROUTE)) stop(true);
    }

    private void resetClock() {
        lowTicks = nextProbe = 0;
    }

    @Override void stop(boolean connected) {
        run = null;
        resetClock();
    }
}
