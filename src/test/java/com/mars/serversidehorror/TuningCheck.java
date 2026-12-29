package com.mars.serversidehorror;

import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;

import static com.mars.serversidehorror.EventCause.*;
import static com.mars.serversidehorror.EventId.*;
import static com.mars.serversidehorror.EventOutcome.Phase.*;
import static com.mars.serversidehorror.SettingsCheck.require;

/** Drive complete runs. A disabled sibling must not be used as a helper or see a lifecycle notification. */
final class TuningCheck {
    static void run(CommandSourceStack op, BlockPos at, List<ClientboundSoundPacket> sounds,
                    List<ClientboundLevelParticlesPacket> dust) throws Exception {
        var viewer = op.getPlayerOrException();
        try {
            viewer.snapTo(at, 0, 0);
            movement(viewer, sounds);
            mimic(viewer, at, sounds);
            scares(viewer, sounds, dust);
            retries(op);
        } finally {
            PlayerEvents.stop(viewer);
            viewer.snapTo(at, 0, 0);
            sounds.clear();
            dust.clear();
        }
        System.out.println("NIGHTCHECK OK independent sprint owners, output channels, saved cycles and separate retry slots");
    }

    private static void movement(ServerPlayer player, List<ClientboundSoundPacket> sounds) {
        try (var config = new TestSettings()) {
            config.only().set("events.steps.enabled", false)
                    .set("events.mining.tuning.endings", List.of(0, 0, 0, 1))
                    .set("events.mining.tuning.sprint.strides", 3)
                    .set("events.mining.tuning.sprint.volume", 0.75)
                    .set("events.mining.tuning.sprint.pitchVariation", 0)
                    .set("events.mining.tuning.hitVolume", 0)
                    .set("events.mining.tuning.breakVolume", 0)
                    .set("events.mining.tuning.torchTicks", 0)
                    .set("events.mining.tuning.sprint.blocksPerSecond", 20).apply();
            var session = PlayerEvents.of(player);
            session.random = RandomSource.create(811);
            var events = new java.util.ArrayList<EventOutcome>();
            session.runtime.observe(events::add);
            sounds.clear();
            var run = session.runtime.request(MINING, MANUAL);
            require(run.started(), "start the miner on a real platform");
            var miner = PhantomMining.KEY.of(player);
            for (int t = 0; t < 120 && !miner.sprinting(); t++) {
                PlayerEvents.tick();
                require(!Footsteps.busy(player), "miner never enlists the walk");
            }
            require(miner.sprinting() && sounds.isEmpty(), "muted mining with forced sprint ending");
            sounds.clear();
            for (int t = 0; t < 3; t++) PlayerEvents.tick();
            require(run.phase() == COMPLETED && sounds.size() == 3 && sounds.stream().allMatch(p -> p.getVolume() == 0.75f && p.getPitch() == 1f)
                    && events.size() == 2 && events.stream().allMatch(e -> e.id() == MINING), "private three-stride ending");

            config.set("capabilities.sprints", false).apply();
            require(session.runtime.blocked(MINING, MANUAL) == null, "digging can still trigger a retreat");
            config.set("events.mining.tuning.digRange", 0).apply();
            require(!session.runtime.request(MINING, MANUAL).accepted(), "fully muted miner cannot start");
            config.set("events.mining.tuning.breakVolume", 0.25).set("events.mining.tuning.pitchVariation", 0).apply();
            sounds.clear();
            run = session.runtime.request(MINING, MANUAL);
            require(run.started(), "the miner still works with sprints off");
            for (int t = 0; t < 120 && run.live(); t++) {
                PlayerEvents.tick();
                require(!miner.sprinting(), "global sprint veto");
            }
            require(run.phase() == COMPLETED && !sounds.isEmpty() && sounds.stream()
                    .allMatch(p -> p.getVolume() == 0.25f && p.getPitch() == 1f), "only configured break sounds");
            config.set("events.steps.enabled", true).set("events.steps.tuning.walk", false)
                    .set("events.steps.tuning.sprint.strides", 1).apply();
            require(!session.runtime.request(STEPS, MANUAL).accepted(), "no walk or sprint");
            config.set("capabilities.sprints", true).apply();
            sounds.clear();
            var steps = session.runtime.request(STEPS, MANUAL);
            PlayerEvents.tick();
            require(steps.phase() == COMPLETED && sounds.size() == 1, "sprint without walk");
        } finally { PlayerEvents.stop(player); }
    }

    private static void mimic(ServerPlayer player, BlockPos at, List<ClientboundSoundPacket> sounds) {
        boolean onGround = player.onGround();
        try (var config = new TestSettings()) {
            config.only().set("events.mimic.tuning.delayedTicks", 0).set("events.mimic.tuning.minLearningTicks", 0)
                    .set("events.mimic.tuning.maxLearningTicks", 0).set("events.mimic.tuning.minCloseTicks", 0)
                    .set("events.mimic.tuning.maxCloseTicks", 0).set("events.mimic.tuning.shriek", false)
                    .set("events.mimic.tuning.lastStep", false).set("events.mimic.tuning.skipProbability", 0)
                    .set("events.mimic.tuning.jitterProbability", 0).apply();
            var runtime = EventRuntime.of(player);
            var echo = runtime.request(MIMIC, MANUAL);
            sounds.clear();
            player.snapTo(player.getX(), player.getY(), player.getZ() + 0.2, 0, 0);
            player.setOnGround(true);
            EventCatalog.stepped(player);
            PlayerEvents.tick();
            require(MimicSteps.KEY.of(player).phase() == MimicSteps.Phase.MATCHED && sounds.size() == 1,
                    "skipped mimic phases match instantly");
            for (int t = 0; t < 12; t++) PlayerEvents.tick();
            require(echo.phase() == COMPLETED && sounds.size() == 1, "no final step or shriek");
        } finally {
            PlayerEvents.stop(player);
            player.snapTo(at, 0, 0);
            player.setOnGround(onGround);
        }
    }

    private static void scares(ServerPlayer player, List<ClientboundSoundPacket> sounds,
                               List<ClientboundLevelParticlesPacket> dust) {
        try (var config = new TestSettings()) {
            config.only().set("events.jumpscare.tuning.particles", false)
                    .set("events.jumpscare.tuning.stableTicks", 2)
                    .set("events.jumpscare.tuning.volume", 0.5).apply();
            var saved = player.level().getServer().overworld().getDataStorage().computeIfAbsent(SavedDataHorror.TYPE);
            var before = saved.cycle(player.getUUID());
            var runtime = EventRuntime.of(player);
            sounds.clear();
            dust.clear();
            var queued = runtime.request(JUMPSCARE, OPERATOR);
            PlayerEvents.tick();
            require(queued.phase() == QUEUED && sounds.isEmpty(), "deferred sound waits for stability");
            PlayerEvents.tick();
            require(queued.phase() == COMPLETED && runtime.request(JUMPSCARE, MANUAL).phase() == COMPLETED
                    && sounds.size() == 2 && sounds.getFirst().getVolume() == 0.5f && dust.isEmpty()
                    && saved.cycle(player.getUUID()).equals(before), "cue only leaves mask history unchanged");
            config.set("capabilities.privateSounds", false).apply();
            require(runtime.request(JUMPSCARE, MANUAL).phase() == REJECTED, "no output, no encounter");
            config.set("events.jumpscare.tuning.particles", true).set("events.jumpscare.tuning.overrideLimiter", false).apply();
            require(runtime.request(JUMPSCARE, MANUAL).started() && sounds.size() == 2 && !dust.isEmpty(),
                    "global sound veto leaves the mask visible");
            require(dust.stream().noneMatch(ClientboundLevelParticlesPacket::overrideLimiter), "respect particle preference");
        } finally {
            PlayerEvents.stop(player);
            Jumpscares.disconnected(player);
        }
    }

    private static void retries(CommandSourceStack op) throws Exception {
        var player = op.getPlayerOrException();
        var commands = op.getServer().getCommands().getDispatcher();
        try (var config = new TestSettings()) {
            config.only().set("events.starer.tuning.manualAttempts", 2)
                    .set("events.starer.tuning.manualRetryTicks", 1).apply();
            var runtime = EventRuntime.of(player);
            require(commands.execute("spawnFakePlayer @s Alex 32 true", op) == 1 && runtime.queued(WATCHER),
                    "hidden request queued on flat terrain");
            require(commands.execute("spawnFakePlayer @s Alex 32 false", op) == 1 && runtime.queued(STARER),
                    "visible request has a separate attempt budget");
            require(commands.execute("horror watcher cancel", op) == 1 && !runtime.has(WATCHER) && runtime.queued(STARER),
                    "watcher cancel preserves starer");
            PlayerEvents.tick();
            require(!runtime.has(STARER) && runtime.lastFailure(STARER) != null, "second visible attempt expires");
        } finally { PlayerEvents.stop(player); }
    }
}
