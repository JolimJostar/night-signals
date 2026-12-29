package com.mars.serversidehorror;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.clock.WorldClock;
import net.minecraft.world.clock.WorldClocks;
import net.minecraft.world.level.gamerules.GameRules;

public final class NightClock {
    private static Holder<WorldClock> clock(ServerLevel level) {
        return level.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK).getOrThrow(WorldClocks.OVERWORLD);
    }

    public static boolean freeze(ServerLevel level) {
        var data = level.getDataStorage().computeIfAbsent(SavedDataHorror.TYPE);
        var manager = level.clockManager();
        var clock = clock(level);
        if (!data.getLongNight() && (!level.getGameRules().get(GameRules.ADVANCE_TIME)
                || manager.getInstance(clock).isPaused())) return false;
        long time = manager.getInstance(clock).totalTicks();
        manager.setTotalTicks(clock, Math.floorDiv(time, 24000L) * 24000L + 18000);
        manager.setPaused(clock, true);
        data.setLongNight(true);
        return true;
    }

    public static void release(ServerLevel level) {
        var data = level.getDataStorage().computeIfAbsent(SavedDataHorror.TYPE);
        if (data.getLongNight()) {
            level.clockManager().setPaused(clock(level), false);
            data.setLongNight(false);
        }
    }

    public static void tick(ServerLevel level) {
        var data = level.getDataStorage().computeIfAbsent(SavedDataHorror.TYPE);
        if (data.getLongNight()) {
            if (CommonClass.chanceOneIn(12000)) release(level);
        } else if (ServersideHorrorConfig.long_night_enable && CommonClass.isGracePeriodUp(level)
                && Math.floorMod(level.getOverworldClockTime(), 24000L) == 18000
                && CommonClass.chanceOneIn(ServersideHorrorConfig.long_night_chance)) {
            if (freeze(level)) {
                for (var player : level.getServer().getPlayerList().getPlayers())
                    PlayerEvents.of(player).events.longNight();
            }
        }
    }

    private NightClock() {}
}
