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
            pacing(player);
            pair(player);
            preview(player);
            timeouts(player, at);
        } finally {
            PlayerEvents.stop(player);
            player.snapTo(at, 0, 0);
        }
        System.out.println("NIGHTCHECK OK runtime notice order, cleanup, admission, cooldowns, fixed pairs, preview, expiry");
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
            require(runtime.busy() && delayed.queued(), "queued notice");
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

    private static void pacing(ServerPlayer player) {
        try (var config = new TestSettings()) {
            config.only("splash").set("events.splash.cooldownSeconds", 1)
                    .set("events.splash.personalGrace", false).apply();
            var runtime = EventRuntime.of(player);
            var miss = runtime.request(SPLASH, NATURAL, r -> r.fail("no floor"));
            require(!miss.accepted() && "no floor".equals(runtime.lastFailure(SPLASH)), "rejection reason retained");
            var job = runtime.request(SPLASH, NATURAL, EventRun::queue);
            require(job.queued() && runtime.escalation.available() && runtime.queued(SPLASH), "no grace while pending");
            require(!runtime.request(SPLASH, NATURAL, EventRun::queue).accepted(), "duplicate pending job denied");
            job.cancel("no match");
            require(runtime.blocked(SPLASH, NATURAL) == null && runtime.escalation.available(), "cancel before start costs nothing");
            var success = runtime.request(SPLASH, NATURAL, r -> true);
            require(success.phase() == COMPLETED && runtime.lastFailure(SPLASH) == null, "start clears failure");
            require(runtime.blocked(SPLASH, NATURAL) != null && runtime.blocked(SPLASH, MANUAL) == null,
                    "individual cooldown allows manual testing");
            config.set("events.splash.oneIn", Integer.MAX_VALUE).apply();
            for (int i = 0; i < 19; i++) runtime.tick();
            require(runtime.blocked(SPLASH, NATURAL) != null, "cooldown held for 19 ticks");
            runtime.tick();
            require(runtime.blocked(SPLASH, NATURAL) == null, "cooldown elapsed on tick 20");
            config.only("mimic").set("events.mimic.oneIn", 1).set("escalation.enabled", false)
                    .set("escalation.graceSeconds", 1).apply();
            NaturalEvents.tick(player);
            require(runtime.has(MIMIC) && runtime.escalation.graceTicks() == 20, "natural starts grace without a pair");
            config.set("events.mimic.enabled", false).apply();
            PlayerEvents.tick();
            require(!runtime.has(MIMIC), "active effect rechecks policy");
            for (int i = 0; i < 20; i++) runtime.tick();
            require(runtime.escalation.available(), "grace ends");
        } finally {
            PlayerEvents.stop(player);
        }
    }

    private static void pair(ServerPlayer player) {
        try (var config = new TestSettings()) {
            config.only("splash").set("events.steps.followUpWeight", 3).set("events.mimic.followUpWeight", 2)
                    .set("events.jumpscare.followUpWeight", 0).apply();
            var choices = new EventId[] {STEPS, JUMPSCARE, MIMIC};
            for (int i = 0; i < 5; i++) {
                var selected = choices[Escalation.choose(choices, choices.length, i)];
                require(selected == (i < 3 ? STEPS : MIMIC), "weighted follower boundary " + i);
            }
        }
        try (var config = new TestSettings()) {
            config.only("tab_join").set("escalation.minDelayTicks", 1).set("escalation.maxDelayTicks", 1)
                    .set("escalation.graceSeconds", 1).set("events.mimic.followUp", true)
                    .set("events.mimic.oneIn", 0).set("events.steps.followUp", true)
                    .set("events.steps.followUpWeight", 0).apply();
            var runtime = EventRuntime.of(player);
            var notices = new ArrayList<EventOutcome>();
            runtime.observe(notices::add);
            runtime.request(TAB_JOIN, NATURAL, r -> true);
            require(!runtime.escalation.available() && runtime.escalation.graceTicks() == 0, "awaiting follow-up");
            runtime.tick();
            require(runtime.has(MIMIC) && runtime.escalation.graceTicks() == 20, "zero roll can still be a follower");
            config.set("events.tab_join.natural", false).apply();
            for (int i = 0; i < 100; i++) runtime.tick();
            require(notices.stream().filter(n -> n.cause() == FOLLOW_UP && n.phase() == STARTED).count() == 1,
                    "follower cannot open a second pair");
        } finally {
            PlayerEvents.stop(player);
        }
        try (var config = new TestSettings()) {
            config.only("tab_join").set("escalation.minDelayTicks", 1).set("escalation.maxDelayTicks", 1)
                    .set("escalation.maxWaitTicks", 2).set("events.jumpscare.followUp", true).apply();
            var runtime = EventRuntime.of(player);
            runtime.request(TAB_JOIN, NATURAL, r -> true);
            runtime.tick();
            require(runtime.queued(JUMPSCARE) && runtime.escalation.graceTicks() == 0, "no early grace for queued follower");
            runtime.tick();
            runtime.tick();
            require(!runtime.queued(JUMPSCARE) && runtime.escalation.graceTicks() > 0,
                    "blocked follow-up timeout starts quiet period after opener");
            PlayerEvents.tick();
            require(!runtime.has(JUMPSCARE), "expired follower stays cancelled");
        } finally {
            PlayerEvents.stop(player);
        }
    }

    private static void preview(ServerPlayer player) {
        try (var config = new TestSettings()) {
            config.only().set("events.steps.tuning.sprint.enabled", false).set("events.steps.tuning.manualLength", 1)
                    .set("events.jumpscare.tuning.stableTicks", 1).set("events.jumpscare.tuning.designs", List.of(1))
                    .set("escalation.previewDelayTicks", 2).set("events.jumpscare.manual", false).apply();
            var runtime = EventRuntime.of(player);
            require(!runtime.request(EventId.PREVIEW, MANUAL).accepted() && !runtime.has(STEPS), "preflight both preview effects");
            config.set("events.jumpscare.manual", true).set("events.steps.enabled", false).apply();
            require(!runtime.request(EventId.PREVIEW, MANUAL).accepted(), "step veto on preview");
            config.set("events.steps.enabled", true).apply();
            var notices = new ArrayList<EventOutcome>();
            var remove = runtime.observe(notices::add);
            var preview = runtime.request(EventId.PREVIEW, MANUAL);
            require(preview.started() && runtime.has(STEPS), "preview starts");
            player.setXRot(-20);
            for (int i = 0; i < 12; i++) {
                PlayerEvents.tick();
                runtime.tick();
            }
            require(preview.phase() == COMPLETED && runtime.escalation.available(), "preview ends without automatic grace");
            var start = notices.stream().filter(n -> n.id() == JUMPSCARE && n.phase() == STARTED).findFirst().orElseThrow();
            var end = notices.stream().filter(n -> n.id() == EventId.PREVIEW && n.phase() == COMPLETED).findFirst().orElseThrow();
            require(notices.indexOf(start) < notices.indexOf(end), "nested notices preserve effect order");
            int size = notices.size();
            remove.run();
            runtime.request(STEPS, MANUAL);
            require(notices.size() == size, "unsubscribe detaches observer");
            for (int i = 0; i < 12; i++) PlayerEvents.tick();
            preview = runtime.request(EventId.PREVIEW, MANUAL);
            require(preview.started(), "new preview");
            config.set("events.preview.enabled", false).apply();
            PlayerEvents.tick();
            runtime.tick();
            require(preview.phase() == CANCELLED && runtime.escalation.available()
                    && !runtime.has(STEPS) && !runtime.has(JUMPSCARE), "hard off cancels preview children");
        } finally {
            PlayerEvents.stop(player);
            player.setXRot(0);
        }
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
            require(bolt.phase() == EXPIRED && reveal.phase() == EXPIRED && runtime.escalation.available(),
                    "conditions time out without spending grace " + bolt.phase() + " " + reveal.phase());
        } finally {
            player.level().setBlockAndUpdate(roof, original);
            LightningCheck.settleLight(player);
            PlayerEvents.stop(player);
        }
    }
}
