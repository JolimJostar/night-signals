package com.mars.serversidehorror;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;

import static com.mars.serversidehorror.EventCause.*;
import static com.mars.serversidehorror.EventId.*;
import static com.mars.serversidehorror.EventOutcome.Phase.*;
import static com.mars.serversidehorror.SettingsCheck.require;

final class RuntimeCheck {
    static void run(ServerPlayer player, BlockPos at) throws InterruptedException {
        try {
            lifecycle(player);
            notifications(player);
            conflicts(player);
            pacing(player);
            standalone(player);
            timeouts(player, at);
        } finally {
            PlayerEvents.stop(player);
            player.snapTo(at, 0, 0);
        }
        System.out.println("NIGHTCHECK OK runtime notice order, cleanup, admission, cooldowns, personal grace, expiry");
    }

    private static void lifecycle(ServerPlayer player) {
        var runtime = EventRuntime.of(player);
        var observed = new ArrayList<EventOutcome>();
        runtime.observe(observed::add);
        try (var config = new TestSettings()) {
            config.only().apply();
            var rejected = runtime.request(STEPS, NATURAL, EventRun::start);
            var instant = runtime.request(SPLASH, MANUAL, r -> true);
            var delayed = runtime.request(MINING, MANUAL, EventRun::queue);
            require(runtime.queued(MINING) && delayed.queued(), "queued notice");
            delayed.start();
            delayed.complete();
            delayed.cancel("late");
            delayed.expire("late");
            var expired = runtime.request(LIGHTNING, MANUAL, EventRun::queue);
            expired.expire("timed out");
            var cancelled = runtime.request(MIMIC, MANUAL, EventRun::start);
            PlayerEvents.stop(player);
            require(observed.stream().map(EventOutcome::phase).toList().equals(
                    List.of(REJECTED, STARTED, COMPLETED, QUEUED, STARTED, COMPLETED, QUEUED, EXPIRED, STARTED, CANCELLED)),
                    "ordered, terminal exactly once " + observed);
            require(observed.stream().map(EventOutcome::sequence).toList().equals(
                    List.of(1L, 2L, 2L, 3L, 3L, 3L, 4L, 4L, 5L, 5L)), "request correlation");
            require(observed.stream().allMatch(n -> n.viewer().equals(player.getUUID())
                    && n.dimension().equals(runtime.dimension)), "viewer context");
            require(!rejected.accepted() && instant.started() && delayed.started() && !expired.started()
                    && cancelled.phase() == CANCELLED && !cancelled.valid(), "acceptance vs visible effect");
            require(!runtime.request(STEPS, MANUAL, EventRun::start).accepted() && observed.size() == 10,
                    "stopped session cannot be reused");
            var fresh = EventRuntime.of(player);
            var receipts = new ArrayList<EventOutcome>();
            java.util.function.Consumer<EventOutcome> listener = notice -> {
                receipts.add(notice);
                try {
                    fresh.request(STEPS, MANUAL);
                    throw new AssertionError("recursive dispatch allowed");
                } catch (IllegalStateException expected) {
                    require(expected.getMessage().contains("later tick"), "listener guard");
                }
                try {
                    PlayerEvents.stop(player);
                    throw new AssertionError("recursive session stop allowed");
                } catch (IllegalStateException expected) {
                    require(PlayerEvents.find(player) != null, "session removed before notification finished");
                }
            };
            var unsubscribe = fresh.observe(listener);
            var second = fresh.observe(listener);
            unsubscribe.run();
            unsubscribe.run();
            fresh.request(SPLASH, MANUAL, r -> true);
            require(receipts.size() == 2 && fresh.owns(receipts.getFirst())
                    && receipts.getFirst().sequence() == observed.getFirst().sequence()
                    && !fresh.owns(observed.getFirst()) && !runtime.owns(observed.getFirst()),
                    "reconnect and repeated unsubscribe cannot confuse sessions");
            second.run();
            fresh.request(SPLASH, MANUAL, r -> true);
            require(receipts.size() == 2 && !fresh.has(STEPS), "listener release and recursive dispatch prevention");
            PlayerEvents.stop(player);
        }
    }

    private static void notifications(ServerPlayer player) {
        try (var config = new TestSettings()) {
            config.only().apply();
            var runtime = EventRuntime.of(player);
            var receipts = new ArrayList<EventOutcome>();
            var queued = runtime.request(MINING, MANUAL, EventRun::queue);
            runtime.onTerminal(queued.sequence, receipts::add);
            runtime.request(SPLASH, MANUAL, run -> true);
            queued.start();
            queued.discover();
            require(receipts.isEmpty(), "other requests, start and discovery are not terminal");
            queued.complete();
            queued.cancel("late");
            require(receipts.size() == 1 && receipts.getFirst().phase() == COMPLETED, "one terminal reply");

            receipts.clear();
            var listener = runtime.observe(receipts::add);
            runtime.request(SPLASH, MANUAL, run -> {
                PlayerEvents.stop(player);
                return true;
            });
            require(receipts.stream().map(EventOutcome::phase).toList().equals(List.of(STARTED, COMPLETED)),
                    "a transfer can finish its request while the session closes");
            listener.run();
            require(!runtime.request(SPLASH, MANUAL, run -> true).accepted() && receipts.size() == 2,
                    "closed subscriptions released after transfer");
        }
    }

    private static void conflicts(ServerPlayer player) {
        var runtime = EventRuntime.of(player);
        try {
            var run = new EventRun(runtime, WATCHER, MANUAL, 1);
            run.queue();
            var live = List.of(run);
            require(EventConflicts.blocked(KNOCKING, MANUAL, live) != null
                    && EventConflicts.blocked(SPLASH, NATURAL, live) == null
                    && "Event already pending.".equals(EventConflicts.blocked(WATCHER, NATURAL, live)),
                    "a queued watcher reserves knocking and duplicate rolls only");
            run.start();
            require(EventConflicts.blocked(SPLASH, NATURAL, live) != null
                    && EventConflicts.blocked(SPLASH, MANUAL, live) == null
                    && EventConflicts.blocked(ARCHER, MANUAL, live) != null,
                    "manual overlap, idle requirement and exclusive encounter");
            run.complete();
            var steps = new EventRun(runtime, STEPS, NATURAL, 2);
            steps.queue();
            for (var id : List.of(STEPS, SPRINT, MIMIC))
                require("Footsteps already active.".equals(EventConflicts.blocked(id, NATURAL, List.of(steps))),
                        "movement conflict takes priority " + id);
            steps.cancel("done");
        } finally {
            PlayerEvents.stop(player);
        }
    }

    private static void pacing(ServerPlayer player) {
        try (var config = new TestSettings()) {
            config.only("splash").set("events.splash.cooldownSeconds", 1)
                    .set("events.splash.personalGrace", false).apply();
            var runtime = EventRuntime.of(player);
            var miss = runtime.request(SPLASH, NATURAL, r -> r.fail("no floor"));
            require(!miss.accepted() && "no floor".equals(runtime.lastFailure(SPLASH)), "rejection reason retained");
            var job = runtime.request(SPLASH, NATURAL, EventRun::queue);
            require(job.queued() && runtime.pacing.available() && runtime.queued(SPLASH), "no grace while pending");
            require(!runtime.request(SPLASH, NATURAL, EventRun::queue).accepted(), "duplicate pending job denied");
            job.cancel("no match");
            require(runtime.blocked(SPLASH, NATURAL) == null && runtime.pacing.available(), "cancel before start costs nothing");
            var success = runtime.request(SPLASH, NATURAL, r -> true);
            require(success.phase() == COMPLETED && runtime.lastFailure(SPLASH) == null, "start clears failure");
            require(runtime.blocked(SPLASH, NATURAL) != null && runtime.blocked(SPLASH, MANUAL) == null,
                    "individual cooldown allows manual testing");
            config.set("events.splash.oneIn", Integer.MAX_VALUE).apply();
            for (int i = 0; i < 19; i++) runtime.tick();
            require(runtime.blocked(SPLASH, NATURAL) != null, "cooldown held for 19 ticks");
            runtime.tick();
            require(runtime.blocked(SPLASH, NATURAL) == null, "cooldown elapsed on tick 20");
            config.only("mimic").set("events.mimic.oneIn", 1)
                    .set("pacing.graceSeconds", 1).apply();
            NaturalEvents.tick(player);
            require(runtime.has(MIMIC) && runtime.pacing.graceTicks() == 20, "natural starts grace without a pair");
            config.set("events.mimic.enabled", false).apply();
            PlayerEvents.tick();
            require(!runtime.has(MIMIC), "active effect rechecks policy");
            for (int i = 0; i < 20; i++) runtime.tick();
            require(runtime.pacing.available(), "grace ends");
        } finally {
            PlayerEvents.stop(player);
        }
    }

    private static void standalone(ServerPlayer player) {
        // Every former opener should start grace directly. Advance past both old delay and wait windows.
        for (var id : List.of(TAB_JOIN, VISITOR, WATCHER, STARER, RANDOM_STARER, JUMPSCARE, MINING,
                STEPS, SPRINT, MIMIC, DUNGEON, BEDROCK, LONG_NIGHT)) {
            try (var config = new TestSettings()) {
                config.only(id.key).set("events." + id.key + ".oneIn", 1).apply();
                var runtime = EventRuntime.of(player);
                var notices = new ArrayList<EventOutcome>();
                runtime.observe(notices::add);
                require(runtime.request(id, NATURAL, run -> true).phase() == COMPLETED, "start " + id);
                require(runtime.pacing.graceTicks() == 6000, "immediate personal grace " + id);
                for (int i = 0; i < 1800; i++) runtime.tick();
                require(runtime.pacing.graceTicks() == 4200 && notices.size() == 2
                        && notices.stream().allMatch(n -> n.id() == id), "standalone natural event " + id);
            } finally {
                PlayerEvents.stop(player);
            }
        }
        // Turning the personal break off must not revive the old random second event.
        try (var config = new TestSettings()) {
            config.only("steps").set("pacing.graceEnabled", false).apply();
            var runtime = EventRuntime.of(player);
            var notices = new ArrayList<EventOutcome>();
            runtime.observe(notices::add);
            require(runtime.request(STEPS, NATURAL, run -> true).started(), "start without grace");
            config.only().apply();
            for (int i = 0; i < 1800; i++) runtime.tick();
            require(runtime.pacing.available() && notices.size() == 2, "no delayed requests without grace");
        } finally {
            PlayerEvents.stop(player);
        }
        System.out.println("NIGHTCHECK OK 13 standalone natural events, immediate grace and no delayed requests");
    }

    private static void timeouts(ServerPlayer player, BlockPos at) throws InterruptedException {
        var roof = at.above(4);
        var original = player.level().getBlockState(roof);
        try (var config = new TestSettings()) {
            config.only("lightning", "jumpscare").set("events.lightning.tuning.timeoutTicks", 2)
                    .set("events.jumpscare.tuning.stableTicks", 2).set("events.jumpscare.tuning.timeoutTicks", 3).apply();
            player.level().setBlockAndUpdate(roof, Blocks.STONE.defaultBlockState());
            LightningCheck.settleLight(player);
            var runtime = EventRuntime.of(player);
            var bolt = runtime.request(LIGHTNING, NATURAL);
            var reveal = runtime.request(JUMPSCARE, NATURAL);
            require(bolt.queued() && reveal.queued(), "independent queues");
            for (int i = 0; i < 5; i++) {
                player.setYRot(10 * i);
                PlayerEvents.tick();
            }
            require(bolt.phase() == EXPIRED && reveal.phase() == EXPIRED && runtime.pacing.available(),
                    "conditions time out without spending grace " + bolt.phase() + " " + reveal.phase());
        } finally {
            player.level().setBlockAndUpdate(roof, original);
            LightningCheck.settleLight(player);
            PlayerEvents.stop(player);
        }
    }
}
