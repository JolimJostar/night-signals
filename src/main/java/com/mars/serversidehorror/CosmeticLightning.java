package com.mars.serversidehorror;

import java.util.ArrayDeque;
import java.util.UUID;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.phys.Vec3;

/** A shared flash, tracked separately in each viewer's session for cleanup. */
final class CosmeticLightning extends SessionPart {
    static final SessionKey<CosmeticLightning> KEY = new SessionKey<>(CosmeticLightning::new);
    private record Flash(int id, long expires, EventRun origin) {}
    private final ArrayDeque<Flash> flashes = new ArrayDeque<>();
    private final ServerPlayer viewer;
    private EventRun pending;
    private int waiting;
    private long ticks;

    private CosmeticLightning(ServerPlayer viewer) { this.viewer = viewer; }

    static boolean request(EventRun run) {
        var part = KEY.of(run.player);
        var options = run.id.options(Tuning.Bolt.class);
        // Grace retries own their five-second cadence, including the sky check.
        if (run.cause == EventCause.MANUAL || run.fromGrace) {
            if (!part.ready(options)) return run.fail("Stand under open sky. No strike queued.");
            show(run, options);
            return true;
        }
        if (part.pending != null) return run.fail("Lightning already pending.");
        part.pending = run;
        part.waiting = 0;
        return run.queue();
    }

    private boolean ready(Tuning.Bolt options) {
        return !options.requireSky() || viewer.level().canSeeSky(viewer.blockPosition());
    }

    private static void show(EventRun run, Tuning.Bolt options) {
        var target = run.player;
        var level = target.level();
        // A visual-only world entity could still power rods and clean copper. Clients play both sounds.
        var bolt = new ClientboundAddEntityPacket(level.getNextEntityId(), UUID.randomUUID(),
                target.getX(), target.getY(), target.getZ(), 0, 0, EntityTypes.LIGHTNING_BOLT, 0, Vec3.ZERO, 0);
        send(target, bolt, options, run);
        run.start();
        if (!options.share()) return;
        var chunk = target.chunkPosition();
        var chunks = level.getChunkSource().chunkMap;
        var server = level.getServer();
        var players = server.getPlayerList();
        int range = server.getScaledTrackingDistance(EntityTypes.LIGHTNING_BOLT.clientTrackingRange() * 16);
        for (var viewer : players.getPlayers()) {
            if (viewer == target || viewer.level() != level || viewer.hasDisconnected()) continue;
            int view = Math.max(2, Math.min(viewer.requestedViewDistance(), players.getViewDistance()));
            double limit = Math.min(view * 16, range);
            if (options.maxViewerDistance() > 0) limit = Math.min(limit, options.maxViewerDistance());
            if (viewer.position().subtract(target.position()).horizontalDistanceSqr() <= limit * limit
                    && chunks.isChunkTracked(viewer, chunk.x(), chunk.z()))
                send(viewer, bolt, options, null);
        }
    }

    private static void send(ServerPlayer viewer, ClientboundAddEntityPacket bolt, Tuning.Bolt options, EventRun origin) {
        var part = KEY.of(viewer);
        viewer.connection.send(bolt);
        part.flashes.addLast(new Flash(bolt.getId(), part.ticks + options.lifetimeTicks(), origin));
    }

    @Override void tick() {
        ticks++;
        while (!flashes.isEmpty() && flashes.getFirst().expires() <= ticks) {
            var flash = flashes.removeFirst();
            viewer.connection.send(new ClientboundRemoveEntitiesPacket(flash.id()));
            if (flash.origin() != null) flash.origin().complete();
        }
        if (pending == null) return;
        var options = pending.id.options(Tuning.Bolt.class);
        if (!pending.valid() || ++waiting > options.timeoutTicks()) {
            pending.expire("No open sky.");
            pending = null;
        } else if (ready(options)) {
            var run = pending;
            pending = null;
            show(run, options);
        }
    }

    @Override void stop(boolean connected) {
        if (connected) for (var flash : flashes) viewer.connection.send(new ClientboundRemoveEntitiesPacket(flash.id()));
        flashes.clear();
    }
}
