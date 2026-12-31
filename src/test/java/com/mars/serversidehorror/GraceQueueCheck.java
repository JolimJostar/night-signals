package com.mars.serversidehorror;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;

import static com.mars.serversidehorror.EventCause.*;
import static com.mars.serversidehorror.EventId.*;
import static com.mars.serversidehorror.EventOutcome.Phase.*;
import static com.mars.serversidehorror.SettingsCheck.require;

/** Advance the actual scheduler in server ticks, including five minutes with an unsuitable first choice. */
public final class GraceQueueCheck {
    public static void run(CommandSourceStack op, ServerPlayer viewer, ServerPlayer other, BlockPos at,
                           List<Packet<?>> nearby, List<ClientboundSoundPacket> sounds) throws Exception {
        try {
            viewer.snapTo(at, 0, 0);
            nearby.clear();
            sounds.clear();
            busy(viewer);
            PlayerEvents.stop(viewer);
            deadline(viewer, sounds);
            PlayerEvents.stop(viewer);
            expiry(viewer, other);
            require(!sounds.isEmpty() && nearby.isEmpty(), "only the correct viewer hears the next event, sounds="
                    + sounds.size() + ", nearby=" + nearby.size());
            PlayerEvents.stop(viewer);
            sounds.clear();
            delayed(viewer, sounds);
            PlayerEvents.stop(viewer);
            policy(op, viewer, other);
            System.out.println("NIGHTCHECK OK personal FIFO, duplicates, 60 attempts, five-minute expiry, delayed start, isolation and stop");
        } finally {
            PlayerEvents.stop(viewer);
            PlayerEvents.stop(other);
            viewer.snapTo(at, 0, 0);
            sounds.clear();
            nearby.clear();
        }
    }

    private static EventRuntime begin(ServerPlayer viewer, TestSettings config) {
        config.only("tab_join").set("pacing.graceSeconds", 1).apply();
        var state = PlayerEvents.of(viewer);
        state.random = RandomSource.create(42);
        require(state.runtime.request(TAB_JOIN, NATURAL, run -> true).started(), "personal break begins");
        return state.runtime;
    }

    private static void busy(ServerPlayer viewer) {
        try (var config = new TestSettings()) {
            var runtime = EventRuntime.of(viewer);
            var q = runtime.graceQueue;
            config.only("stare").set("pacing.graceEnabled", false).set("events.stare.oneIn", 1)
                    .set("events.stare.tuning.minMobs", 64).apply();
            var notices = new ArrayList<EventOutcome>();
            runtime.observe(notices::add);
            runtime.tick();
            require(q.position(STARE) == 1 && notices.size() == 1 && notices.getFirst().phase() == REJECTED,
                    "idle roll tries immediately and retains an unsuitable event");
            config.only("stare", "sprint").set("events.sprint.oneIn", 1).apply();
            for (int i = 0; i < 99; i++) runtime.tick();
            require(q.position(SPRINT) == 2 && notices.size() == 1, "fresh rolls join behind failed head");
            runtime.tick();
            require(notices.size() == 2 && notices.getLast().id() == STARE, "retry even outside grace");
            var active = runtime.request(KNOCKING, MANUAL, EventRun::start);
            require(active.started(), "command starts during retries");
            config.only("sprint", "mimic").set("events.mimic.oneIn", 1).apply();
            for (int i = 0; i < 6_001; i++) runtime.tick();
            require(q.position(SPRINT) == 1 && q.position(MIMIC) == 2 && !runtime.has(SPRINT),
                    "blocked head removed, live event collects rolls without spending the next window");
            active.complete();
            runtime.tick();
            require(runtime.has(SPRINT) && q.position(MIMIC) == 1, "start in FIFO order after release");
            config.only("mimic").apply();
            runtime.tick();
            require(!runtime.has(MIMIC) && q.position(MIMIC) == 1, "active sprint blocks delivery even without grace");
            for (int i = 0; i < 20; i++) PlayerEvents.tick();
            runtime.tick();
            require(runtime.has(MIMIC) && q.empty(), "next starts once the previous event ends");
        }
    }

    private static void deadline(ServerPlayer viewer, List<ClientboundSoundPacket> sounds) {
        try (var config = new TestSettings()) {
            var runtime = EventRuntime.of(viewer);
            var notices = new ArrayList<EventOutcome>();
            runtime.observe(notices::add);
            config.only("jumpscare", "sprint").set("events.jumpscare.oneIn", 1).set("events.sprint.oneIn", 1)
                    .set("events.jumpscare.tuning.particles", false).set("events.jumpscare.tuning.stableTicks", 2)
                    .set("events.jumpscare.tuning.timeoutTicks", 7_200).apply();
            runtime.tick();
            require(runtime.queued(JUMPSCARE) && runtime.graceQueue.position(SPRINT) == 2,
                    "simultaneous rolls keep catalog order");
            config.only("jumpscare", "sprint", "mimic").set("events.mimic.oneIn", 1).apply();
            for (int i = 1; i < 6_000; i++) {
                if (i < 5_999) viewer.setYRot(i % 2 == 0 ? 0 : 20);
                PlayerEvents.tick();
                runtime.tick();
            }
            require(runtime.queued(JUMPSCARE) && runtime.graceQueue.position(MIMIC) == 3, "collect during pending search");
            PlayerEvents.tick();
            require(notices.getLast().phase() == EXPIRED && sounds.isEmpty(), "expiry beats delivery on tick 6000");
            runtime.tick();
            require(runtime.has(SPRINT) && runtime.graceQueue.position(MIMIC) == 1
                    && !runtime.graceQueue.contains(JUMPSCARE), "no late cue or extra grace at deadline");
            viewer.setYRot(0);
        }
    }

    private static void expiry(ServerPlayer viewer, ServerPlayer other) {
        try (var config = new TestSettings()) {
            var runtime = begin(viewer, config);
            var q = runtime.graceQueue;
            var notices = new ArrayList<EventOutcome>();
            runtime.observe(notices::add);
            config.only("stare").set("events.stare.oneIn", 1).set("events.stare.tuning.minMobs", 64).apply();
            NaturalEvents.tick(viewer);
            // Sprint is earlier in the catalog but its roll succeeds later.
            config.only("stare","sprint").set("events.sprint.oneIn", 1).apply();
            for (int t = 2; t < 20; t++) NaturalEvents.tick(viewer);
            require(q.position(STARE) == 1 && q.position(SPRINT) == 2 && notices.isEmpty()
                    && EventRuntime.of(other).graceQueue.empty(), "FIFO is private and silent in grace");
            NaturalEvents.tick(viewer);
            require(notices.size() == 1 && notices.getFirst().phase() == REJECTED, "immediate attempt on tick 20");
            for (int t = 1; t < 6_000; t++) NaturalEvents.tick(viewer);
            require(notices.size() == 60 && !runtime.has(SPRINT), "no fresh roll cuts the line");
            for (int i = 0; i < notices.size(); i++) {
                var n = notices.get(i);
                require(n.id() == STARE && n.phase() == REJECTED && n.tick() == 20 + i * 100, "exact retry cadence");
            }
            NaturalEvents.tick(viewer);
            require(notices.getLast().tick() == 6_020 && notices.getLast().id() == SPRINT
                    && notices.getLast().phase() == STARTED && runtime.pacing.graceTicks() == 20 && q.empty(),
                    "expired head advances immediately, no duplicate entries");
            for (int i = 0; i < 40; i++) PlayerEvents.tick();
        }
    }

    private static void delayed(ServerPlayer viewer, List<ClientboundSoundPacket> sounds) {
        try (var config = new TestSettings()) {
            var runtime = begin(viewer, config);
            config.only("jumpscare","sprint").set("events.jumpscare.oneIn", 1).set("events.sprint.oneIn", 1)
                    .set("events.jumpscare.tuning.particles", false).set("events.jumpscare.tuning.stableTicks", 3)
                    .set("events.jumpscare.tuning.timeoutTicks", 4).apply();
            for (int t = 0; t < 20; t++) runtime.tick();
            require(runtime.queued(JUMPSCARE) && runtime.graceQueue.position(SPRINT) == 2, "search reserves front");
            for (int t = 1; t < 100; t++) {
                viewer.setYRot(15 * t);
                PlayerEvents.tick();
                runtime.tick();
            }
            require(!runtime.queued(JUMPSCARE) && runtime.graceQueue.position(JUMPSCARE) == 1
                    && sounds.isEmpty(), "expired search stays in front until retry");
            runtime.tick();
            require(runtime.queued(JUMPSCARE), "retry after five seconds");
            for (int i = 0; i < 3; i++) PlayerEvents.tick();
            require(!sounds.isEmpty() && runtime.graceQueue.position(SPRINT) == 1
                    && !runtime.graceQueue.contains(JUMPSCARE) && runtime.pacing.graceTicks() == 20,
                    "steady view starts, spends one entry and gives new grace");
            config.only("sprint").apply();
            for (int i = 0; i < 19; i++) runtime.tick();
            require(!runtime.has(SPRINT), "next choice waits for new grace");
            runtime.tick();
            require(runtime.has(SPRINT) && runtime.graceQueue.empty(), "next choice plays once");
        }
    }

    private static void policy(CommandSourceStack op, ServerPlayer viewer, ServerPlayer other) throws Exception {
        try (var config = new TestSettings()) {
            var runtime = begin(viewer,config);
            var second = begin(other,config);
            config.only("mimic").set("events.mimic.oneIn",1).set("graceDays", 10_000).apply();
            runtime.tick();
            require(runtime.graceQueue.empty(), "world grace does not bank blocked rolls");
            config.set("graceDays",-1).apply();
            runtime.tick();
            second.tick();
            require(runtime.graceQueue.contains(MIMIC) && second.graceQueue.contains(MIMIC), "independent queues");
            var dispatcher = op.getServer().getCommands().getDispatcher();
            require(dispatcher.execute("horror explain mimic",op) == 1
                    && dispatcher.execute("horror stop",op) == 1 && runtime.graceQueue.empty()
                    && second.graceQueue.contains(MIMIC), "personal stop clears only one queue");
            config.set("events.mimic.enabled",false).apply();
            for (int i = 0; i < 19; i++) second.tick();
            require(second.graceQueue.empty() && !second.has(MIMIC), "disabled entry discarded");
        }
    }
}
