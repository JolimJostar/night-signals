package com.mars.serversidehorror;

import java.util.Arrays;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import static com.mars.serversidehorror.EventId.*;
import static com.mars.serversidehorror.SettingsCheck.require;

/** Reproducible workloads. Log timings without imposing machine-dependent pass thresholds. */
final class PerformanceCheck {
    static void run(ServerPlayer player) {
        try (var config = new TestSettings()) {
            config.set("graceDays", 10_000).apply();
            var session = PlayerEvents.of(player);
            session.random = new net.minecraft.world.level.levelgen.LegacyRandomSource(191) {
                @Override public int nextInt(int bound) {
                    throw new AssertionError("A roll ran during world grace");
                }
            };
            var runtime = session.runtime;
            var plan = runtime.plan(Settings.current());
            long started = System.nanoTime();
            for (int i = 0; i < 100_000; i++) runtime.tick();
            long idle = System.nanoTime() - started;
            require(runtime.plan(Settings.current()) == plan, "unexpected roll plan rebuild");
            config.only().apply();
            require(runtime.plan(Settings.current()) != plan, "stale scheduler plan");
            session.random = RandomSource.create(191);
            var options = WATCHER.options(WatcherOptions.class);
            var search = new Watcher.Search();
            long[] samples = new long[61];
            for (int i = -32; i < samples.length; i++) {
                started = System.nanoTime();
                var found = Watcher.find(player, 50, WatcherReveal.Kind.STEP, search, options);
                long elapsed = System.nanoTime() - started;
                require(found.plan() == null, "flat test platform unexpectedly has cover");
                if (i >= 0) samples[i] = elapsed;
            }
            Arrays.sort(samples);
            System.out.println("NIGHTCHECK OK performance 100k grace ticks " + idle / 1000 + " us, 50-block open field median "
                    + samples[30] / 1000 + " us, p95 " + samples[57] / 1000 + " us");
        } finally {
            PlayerEvents.stop(player);
        }
    }
}
