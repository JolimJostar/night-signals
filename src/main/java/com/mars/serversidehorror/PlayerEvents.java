package com.mars.serversidehorror;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/** Player identity, level lifetime and deterministic ticking. All operations run on the server thread. */
public final class PlayerEvents {
    private static final Map<ServerPlayer, PlayerEvents> sessions = new IdentityHashMap<>();
    private static List<PlayerEvents> snapshot;
    private static int first;
    final ServerPlayer owner;
    final ServerLevel level;
    final EventRuntime runtime;
    // Personal rolls must not advance vanilla RNG or another player's schedule.
    net.minecraft.util.RandomSource random = net.minecraft.util.RandomSource.create();
    static net.minecraft.util.RandomSource random(ServerPlayer player) { return of(player).random; }
    private final Map<SessionKey<?>, SessionPart> parts = new IdentityHashMap<>();
    private final List<SessionPart> order = new ArrayList<>();
    private final List<TerrainJob> terrain = new ArrayList<>();
    private int firstJob;
    private boolean closed;

    private PlayerEvents(ServerPlayer player) {
        owner = player;
        level = player.level();
        runtime = new EventRuntime(this);
    }

    static PlayerEvents find(ServerPlayer player) {
        var state = sessions.get(player);
        return state == null || state.level != player.level() ? null : state;
    }

    public static PlayerEvents of(ServerPlayer player) {
        var old = sessions.get(player);
        if (old != null && old.level == player.level()) return old;
        EventRuntime.requireOutsideListener();
        if (old != null) stop(player);
        var state = new PlayerEvents(player);
        sessions.put(player, state);
        snapshot = null;
        EventCatalog.prepare(player);
        return state;
    }

    @SuppressWarnings("unchecked") // Only this method inserts, always with the key's own factory.
    <T extends SessionPart> T part(SessionKey<T> key, boolean create) {
        var part = parts.get(key);
        if (part == null && create && !closed) {
            part = key.create(owner);
            parts.put(key, part);
            if (part instanceof TerrainJob job) terrain.add(job);
            else order.add(part);
        }
        return (T) part;
    }

    static void each(Consumer<PlayerEvents> action) {
        if (snapshot == null) snapshot = List.copyOf(sessions.values());
        for (var state : snapshot) if (!state.closed) action.accept(state);
    }

    static <T extends SessionPart> T first(SessionKey<T> key, java.util.function.Predicate<T> matches) {
        for (var state : sessions.values()) {
            T part = state.part(key, false);
            if (part != null && matches.test(part)) return part;
        }
        return null;
    }

    static ScanBudget scans(ServerPlayer player) { return of(player).runtime.scans; }

    public static void tick() {
        ScanBudget.beginTick();
        Horde.tick();
        if (snapshot == null) snapshot = List.copyOf(sessions.values());
        var states = snapshot;
        // Rotate first access to the shared scan quota when many viewers are active.
        int size = states.size();
        if (size == 0) return;
        first = (first + 1) % size;
        for (int i = 0; i < size; i++) {
            var state = states.get((first + i) % size);
            if (!state.closed) state.advance();
        }
    }

    private void advance() {
        if (!owner.isAlive() || owner.hasDisconnected() || owner.level() != level) {
            stop(owner);
            return;
        }
        runtime.beforeParts();
        // New parts join on the next tick, even if a callback creates one during iteration.
        int size = order.size(), jobs = terrain.size();
        for (int i = 0; i < size && !closed; i++) order.get(i).tick();
        if (!closed) runtime.pacing.overlap();
        // Rotate jobs only when this viewer had access to the shared server quota.
        if (jobs > 1 && ScanBudget.available()) firstJob = (firstJob + 1) % jobs;
        for (int i = 0; i < jobs && !closed; i++) terrain.get((firstJob + i) % jobs).tick();
    }

    public static void stop(ServerPlayer player) {
        EventRuntime.requireOutsideListener();
        var state = sessions.remove(player);
        if (state == null) return;
        snapshot = null;
        state.closed = true;
        boolean connected = player.connection != null && !player.hasDisconnected();
        for (var part : state.order) part.stop(connected);
        for (var job : state.terrain) job.stop(connected);
        state.terrain.clear();
        state.runtime.stop();
        state.parts.clear();
        state.order.clear();
    }

    public static void stopAll() { each(state -> stop(state.owner)); }

    public static void reset() {
        stopAll();
        Horde.reset();
        EventCatalog.reset();
    }
}
