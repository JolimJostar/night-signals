package com.mars.serversidehorror;

import net.minecraft.server.level.ServerPlayer;

/** A flanking wave followed only by a possible low-health death scene. */
final class StagedAttack extends Encounter {
    private static final SessionKey<StagedAttack> KEY = new SessionKey<>(StagedAttack::new);
    private AttackWave wave;
    private int recovery;

    private StagedAttack(ServerPlayer player) { super(player); }

    static boolean request(EventRun run) {
        if (!ready(run)) return false;
        var wave = new AttackWave(run);
        if (!wave.spawn()) return run.fail(Text.pick("Find darkness or nearby monsters with space behind or beside you.",
                "Нужна темнота или монстры поблизости и свободное место сзади или сбоку."));
        var part = KEY.of(run.player);
        part.wave = wave;
        part.run = run;
        run.start();
        wave.engage();
        return true;
    }

    static void ceaseFire(ServerPlayer p) {
        var part = KEY.find(p);
        if (part != null && part.wave != null) part.wave.ceaseFire();
    }

    @Override void advance(boolean low) {
        if (wave != null) {
            if (!wave.done()) return;
            wave.release(true);
            wave = null;
            if (!low) { finish(); return; }
        }
        if (low) tryMimic();
        else if (++recovery >= 100) finish();
    }

    @Override void stop(boolean connected) {
        if (wave != null) wave.release(connected);
        wave = null;
        recovery = 0;
        super.stop(connected);
    }
}
