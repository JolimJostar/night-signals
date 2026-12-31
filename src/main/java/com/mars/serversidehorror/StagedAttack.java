package com.mars.serversidehorror;

import net.minecraft.server.level.ServerPlayer;

/** A flanking wave followed only by a possible low-health death scene. */
final class StagedAttack extends Encounter {
    private static final SessionKey<StagedAttack> KEY = new SessionKey<>(StagedAttack::new);
    private AttackWave wave;

    private StagedAttack(ServerPlayer player) { super(player); }

    static boolean request(EventRun run) {
        if (!ready(run)) return false;
        var wave = new AttackWave(run);
        if (!wave.spawn()) return run.fail(Text.pick("Leave space behind or beside you for the horde.",
                "Нужно свободное место сзади или сбоку для орды."));
        var part = KEY.of(run.player);
        part.wave = wave;
        part.run = run;
        run.start();
        wave.engage();
        return true;
    }

    @Override void advance(boolean low) {
        if (wave.done()) finish();
        else if (low) tryMimic();
    }

    @Override void stop(boolean connected) {
        if (wave != null) wave.release(connected);
        wave = null;
        super.stop(connected);
    }
}
