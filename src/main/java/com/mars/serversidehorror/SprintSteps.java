package com.mars.serversidehorror;

import net.minecraft.server.level.ServerPlayer;

/** A private rush that follows the listener's current position and facing. */
final class SprintSteps extends SessionPart {
    static final SessionKey<SprintSteps> KEY = new SessionKey<>(SprintSteps::new);
    private EventRun run;
    private StepAudio.Sprint sprint;

    private SprintSteps(ServerPlayer player) {}

    static boolean request(EventRun run) {
        var current = KEY.of(run.player);
        if (current.run != null) return run.fail("Footsteps already active.");
        var sprint = new StepAudio.Sprint(run.id.options(Tuning.Sprint.class));
        if (!sprint.audible(run.player)) return run.fail("Stand near solid ground and try again.");
        current.sprint = sprint;
        current.run = run;
        return run.start();
    }

    @Override void tick() {
        if (run == null) return;
        if (!run.valid() || sprint.advance(run.player)) {
            if (run.live()) run.complete();
            run = null;
            sprint = null;
        }
    }
}
