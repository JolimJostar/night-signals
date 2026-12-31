package com.mars.serversidehorror;

import net.minecraft.server.level.ServerPlayer;

/** Low-health rolls are independent of other encounters that stage the same death scene. */
final class MimicDeath extends SessionPart {
    private static final SessionKey<MimicDeath> KEY = new SessionKey<>(p -> new MimicDeath());
    private static final int LOW_HEALTH_TICKS = 60;
    private int delayTicks = LOW_HEALTH_TICKS;
    private int lowTicks;
    private boolean spent;

    // Count low health regardless of cause. Let a player in knockback land before rolling.
    static boolean readyToRoll(ServerPlayer player, Tuning.LowHealth options) {
        var state = KEY.of(player);
        if (player.getHealth() + player.getAbsorptionAmount() > options.maxHealth()) {
            // Only the first healthy tick after an episode shortens the next wait.
            if (state.lowTicks > 0) state.delayTicks = Math.max(20, state.delayTicks - 20);
            state.lowTicks = 0;
            state.spent = false;
        } else if (!state.spent && ++state.lowTicks > state.delayTicks && player.onGround()) {
            state.spent = true;
            return true;
        }
        return false;
    }

    private void resetAfterKill() {
        delayTicks = LOW_HEALTH_TICKS;
        lowTicks = 0;
        spent = true; // Wait for recovery even if the player reconnects still hurt.
    }

    static boolean request(EventRun run) {
        var p = run.player;
        if (p.getHealth() + p.getAbsorptionAmount() > run.id.options(Tuning.LowHealth.class).maxHealth())
            return run.fail("Low health and a safe place to stand are required.");
        if (!MimicScene.begin(run, MimicReturn.Footing.SURROUNDINGS)) return false;
        KEY.of(p).resetAfterKill();
        return true;
    }

    static boolean rejoin(ServerPlayer player) {
        if (!MimicReturn.rejoin(player)) return false;
        KEY.of(player).resetAfterKill();
        return true;
    }
}
