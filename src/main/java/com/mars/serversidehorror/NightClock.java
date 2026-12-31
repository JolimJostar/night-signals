package com.mars.serversidehorror;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.clock.ClockState;
import net.minecraft.world.clock.PackedClockStates;
import net.minecraft.world.clock.WorldClock;
import net.minecraft.world.clock.WorldClocks;
import net.minecraft.world.level.gamerules.GameRules;

import java.util.HashMap;

import static com.mars.serversidehorror.EventId.LONG_NIGHT;

/** A single clock and a single automatic roll for the Overworld. */
public final class NightClock {
    private static Holder<WorldClock> clock(ServerLevel level) {
        return level.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK).getOrThrow(WorldClocks.OVERWORLD);
    }

    static boolean request(EventRun run) {
        var level = run.player.level();
        if (level != level.getServer().overworld()) return run.fail("Run this in the Overworld.");
        if (!freeze(level, run.cause)) return run.fail("Daylight cycle was already off.");
        return run.success("Time frozen for everyone. Use /horror stop all to resume time.");
    }

    static boolean freeze(ServerLevel level, EventCause cause) {
        if (level != level.getServer().overworld() || EventPolicy.blocked(LONG_NIGHT, cause, level) != null)
            return false;
        var data = level.getDataStorage().computeIfAbsent(SavedDataHorror.TYPE);
        var manager = level.clockManager();
        var clock = clock(level);
        if (!data.getLongNight() && (!level.getGameRules().get(GameRules.ADVANCE_TIME)
                || manager.getInstance(clock).isPaused())) return false;
        long time = manager.getInstance(clock).totalTicks();
        manager.setTotalTicks(clock, Math.floorDiv(time, 24000L) * 24000L + LONG_NIGHT.options(Tuning.Night.class).freezeAt());
        pause(level, data, level.getGameTime());
        return true;
    }

    private static void pause(ServerLevel level, SavedDataHorror data, long start) {
        // Take ownership only after the live clock and the clients have been updated.
        level.clockManager().setPaused(clock(level), true);
        data.beginNight(start);
    }

    /** The vanilla clock file must be usable on its own, even after a mid-event autosave. */
    public static PackedClockStates forSave(ServerLevel level, PackedClockStates packed) {
        if (level == null) return packed;
        var key = clock(level);
        var state = packed.clocks().get(key);
        if (state == null || !state.paused()) return packed;
        var data = level.getDataStorage().get(SavedDataHorror.TYPE);
        if (data == null || !data.getLongNight()) return packed;
        var clocks = new HashMap<>(packed.clocks());
        clocks.put(key, new ClockState(state.totalTicks(), state.partialTick(), state.rate(), false));
        return new PackedClockStates(clocks);
    }

    /** Reapply a saved event before the first clock tick, without resetting the duration. */
    public static void restore(ServerLevel level) {
        var data = level.getDataStorage().get(SavedDataHorror.TYPE);
        if (data == null || !data.getLongNight()) return;
        if (disabled(level)) release(level);
        else if (!level.clockManager().getInstance(clock(level)).isPaused()) pause(level, data, data.nightStart());
    }

    /** A subsequent vanilla pause or resume supersedes any event claim. */
    public static void relinquish(ServerLevel level) {
        if (level == null) return;
        var data = level.getDataStorage().get(SavedDataHorror.TYPE);
        if (data != null && data.getLongNight()) data.endNight();
    }

    public static void release(ServerLevel level) {
        var data = level.getDataStorage().get(SavedDataHorror.TYPE);
        if (data != null && data.getLongNight()) level.clockManager().setPaused(clock(level), false);
    }

    private static boolean disabled(ServerLevel level) {
        return !EventPolicy.natural(LONG_NIGHT, level)
                && EventPolicy.blocked(LONG_NIGHT, EventCause.MANUAL, level) != null;
    }

    static boolean tick(ServerLevel level) {
        var data = level.getDataStorage().get(SavedDataHorror.TYPE);
        var options = LONG_NIGHT.options(Tuning.Night.class);
        if (data != null && data.getLongNight()) {
            if (data.nightStart() < 0) data.beginNight(level.getGameTime());
            if (disabled(level)
                    || options.maxDurationTicks() > 0 && level.getGameTime() - data.nightStart() >= options.maxDurationTicks()
                    || Rolls.oneIn(options.releaseOneIn())) release(level);
        } else if (Math.floorMod(level.getOverworldClockTime(), 24000L) == options.freezeAt()
                && EventPolicy.natural(LONG_NIGHT, level) && Rolls.oneIn(LONG_NIGHT.rule().oneIn())
                && freeze(level, EventCause.NATURAL)) {
            return true;
        }
        return false;
    }

    private NightClock() {}
}
