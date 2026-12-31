package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import static com.mars.serversidehorror.EventId.*;
import static com.mars.serversidehorror.EventCause.*;
import static com.mars.serversidehorror.SettingsCheck.require;

/** An actual Fabric initialization per file. No in-memory install and no writes to the source fixture. */
public final class LoadCheck {
    public static void run(MinecraftServer server, String profile) throws Exception {
        var config = Settings.current();
        boolean invalid = profile.equals("invalid") || profile.equals("unsupported");
        boolean disabled = profile.equals("disabled") || invalid;
        require(config.enabled != disabled, "startup enabled " + profile);
        require(ConfigFile.status().startsWith("invalid") == invalid, "invalid status " + profile);
        boolean standalone = profile.equals("missing");
        for (var level : BackroomsLevel.values()) {
            boolean active = !disabled && (!profile.equals("limited") || level.number == 2);
            require((server.getLevel(level.key) != null) == active, "startup dimensions " + profile + level);
        }
        if (profile.equals("save")) SaveCheck.verify(server);
        if (profile.endsWith("manual")) {
            for (var id : ALL)
                require(!id.rule().natural(), "manual profile " + id);
        }
        var at = new BlockPos(40, 80, 40);
        var level = server.overworld();
        level.setBlock(at.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_NONE);
        var player = BackroomsCheck.player(server, "ProfileTester", at);
        try {
            var runtime = EventRuntime.of(player);
            var steps = runtime.request(STEPS, MANUAL);
            require(steps.started() != disabled, "manual command " + profile);
            PlayerEvents.stop(player);
            if (profile.equals("v2-filtered")) {
                require(EventRuntime.of(player).request(MIMIC, NATURAL).started(), "Overworld enabled");
                require(BackroomsCheck.command(player, " 2") == 1, "enter a quiet dimension");
                var inside = EventRuntime.of(player);
                require(!inside.request(MIMIC, NATURAL).accepted() && !inside.request(WATCHER, GAZE).accepted(),
                        "automatic entry points denied inside level 2");
                require(inside.request(MIMIC, MANUAL).started(), "manual test in quiet dimension");
                require(BackroomsCheck.command(player, " leave") == 1 && player.level() == level,
                        "return from quiet dimension");
                require(EventRuntime.of(player).request(MIMIC, NATURAL).started(), "outside filters restored");
            }
            if (profile.endsWith("manual") || disabled) {
                var state = EventRuntime.of(player);
                for (int i = 0; i < 100; i++) NaturalEvents.tick(player);
                for (var id : ALL) require(!state.has(id), "unexpected automatic event " + id);
            }
            if (standalone) {
                require(BackroomsCheck.command(player, "") == 1 && BackroomsLevel.current(player.level()) == BackroomsLevel.LOBBY,
                        "standalone lobby " + profile);
                require(BackroomsCheck.command(player, " 5") == 1 && BackroomsCheck.command(player, " boiler") == 1
                        && player.getY() < 1 && BackroomsCheck.command(player, " leave") == 1 && player.level() == level,
                        "standalone hotel and return " + profile);
            }
            if (disabled || profile.equals("limited")) {
                require(BackroomsCheck.command(player, "") == 0 && player.level() == level, "unexpected entry " + profile);
                if (profile.equals("limited")) {
                    require(BackroomsCheck.command(player, " 2") == 1 && BackroomsCheck.command(player, " leave") == 1,
                            "allowed level and return");
                }
            }
        } finally {
            PlayerEvents.stop(player);
            server.getPlayerList().getPlayers().remove(player);
            TestSettings.operator(player, false);
            player.level().removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
        }
        System.out.println("NIGHTCHECK OK config startup " + profile);
        System.out.println("NIGHTCHECK PASS");
    }
}
