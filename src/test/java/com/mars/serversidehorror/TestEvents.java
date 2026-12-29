package com.mars.serversidehorror;

import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import static com.mars.serversidehorror.EventId.*;
import static com.mars.serversidehorror.EventCause.*;

/** Adapters for the external smoke package. Trigger the same dispatchers as gameplay. */
public final class TestEvents {
    public static boolean fakeSteps(ServerPlayer player) { return EventRuntime.of(player).request(STEPS, OPERATOR).accepted(); }
    static boolean fakeMining(ServerPlayer player) { return EventRuntime.of(player).request(MINING, OPERATOR).accepted(); }
    public static boolean mining(ServerPlayer p) { return PhantomMining.KEY.of(p).active(); }
    public static int watchers(ServerPlayer p) { return WatcherSession.KEY.of(p).count(); }
    public static Set<ServerPlayer> visitors(ServerPlayer p) { return Visitors.KEY.of(p).entries(); }
    public static void realJoin(String name) { EventCatalog.realJoin(name); }
    public static void roll(ServerPlayer player) { NaturalEvents.tick(player); }

    public static boolean show(ServerPlayer player, int number) {
        return EventRuntime.of(player).request(JUMPSCARE, MANUAL, r -> Jumpscares.numbered(r, number)).accepted();
    }

    public static void torch(ServerPlayer p, BlockPos pos, boolean replace) {
        var run = EventRuntime.of(p).request(replace ? REPLACE_TORCHES : BREAK_TORCHES, MANUAL,
                r -> TorchEdits.search(r, pos, 0, 0, 0, false));
        if (!run.queued()) throw new AssertionError("Exact torch request refused " + run.message());
    }

    public static void queue(ServerPlayer p) {
        EventRuntime.of(p).request(JUMPSCARE, OPERATOR);
        EventRuntime.of(p).request(LIGHTNING, OPERATOR);
    }

    public static boolean pending(ServerPlayer p) {
        var runtime = EventRuntime.of(p);
        return runtime.queued(JUMPSCARE) && runtime.queued(LIGHTNING);
    }

    static boolean spawnFakePlayer(ServerPlayer player, String name, int radius, boolean hidden) {
        var id = hidden ? WATCHER : STARER;
        return EventRuntime.of(player).request(id, MANUAL, r -> {
            var result = Apparitions.spawn(r, name, radius, null, new Watcher.Search(), WatcherSession.KEY.of(player));
            return result.spawned();
        }).started();
    }

    static void watch(ServerPlayer player, ServerPlayer fake) {
        EventRuntime.of(player).request(WATCHER, MANUAL, r -> {
            WatcherSession.KEY.of(player).watch(r, fake, false, null, null);
            return r.start();
        });
    }
}
