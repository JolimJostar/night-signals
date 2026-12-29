package com.mars.serversidehorror;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.clock.WorldClock;
import net.minecraft.world.clock.WorldClocks;
import net.minecraft.world.level.gamerules.GameRules;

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
        manager.setPaused(clock, true);
        data.setLongNight(true);
        data.setNightStart(level.getGameTime());
        return true;
    }

    public static void release(ServerLevel level) {
        var data = level.getDataStorage().computeIfAbsent(SavedDataHorror.TYPE);
        if (data.getLongNight()) {
            level.clockManager().setPaused(clock(level), false);
            data.setLongNight(false);
            data.setNightStart(-1);
        }
    }

    static boolean tick(ServerLevel level) {
        var data = level.getDataStorage().computeIfAbsent(SavedDataHorror.TYPE);
        var options = LONG_NIGHT.options(Tuning.Night.class);
        if (data.getLongNight()) {
            if (data.nightStart() < 0) data.setNightStart(level.getGameTime());
            // Never strand a save on a paused clock when its owner switches the event off.
            boolean disabled = !EventPolicy.natural(LONG_NIGHT, level)
                    && EventPolicy.blocked(LONG_NIGHT, EventCause.MANUAL, level) != null
                    && EventPolicy.blocked(LONG_NIGHT, EventCause.OPERATOR, level) != null;
            if (disabled
                    || options.maxDurationTicks() > 0 && level.getGameTime() - data.nightStart() >= options.maxDurationTicks()
                    || CommonClass.chanceOneIn(options.releaseOneIn())) release(level);
        } else if (Math.floorMod(level.getOverworldClockTime(), 24000L) == options.freezeAt()
                && EventPolicy.natural(LONG_NIGHT, level) && CommonClass.chanceOneIn(LONG_NIGHT.rule().oneIn())
                && freeze(level, EventCause.NATURAL)) {
            return true;
        }
        return false;
    }

    private NightClock() {}
}
