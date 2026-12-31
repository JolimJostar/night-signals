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

    @Override void advance(boolean low) {
        // The clock runs during pursuit. Release the attackers only when the scene actually starts
        // or the normal fight ends (escape, defeat or timeout).
        if (wave != null && wave.done(low)) {
            wave.release(true);
            wave = null;
            if (!low) { finish(); return; }
        }
        if (low) tryMimic();
        else if (wave == null && ++recovery >= 100) finish();
    }

    @Override void stop(boolean connected) {
        if (wave != null) wave.release(connected);
        wave = null;
        recovery = 0;
        super.stop(connected);
    }
}
