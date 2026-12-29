package com.mars.serversidehorror;

import java.util.ArrayDeque;
import java.util.UUID;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.phys.Vec3;

/** A shared flash, tracked separately in each viewer's session for cleanup. */
final class CosmeticLightning {
    private record Flash(int id, int expires) {}
    private final ArrayDeque<Flash> flashes = new ArrayDeque<>();
    private int ticks;

    static void show(ServerPlayer target) {
        var level = target.level();
        // Even a visual-only world bolt can power rods and clean copper.
        // Vanilla clients and Geyser supply both sounds from the spawn packet.
        var bolt = new ClientboundAddEntityPacket(level.getNextEntityId(), UUID.randomUUID(),
                target.getX(), target.getY(), target.getZ(), 0, 0, EntityTypes.LIGHTNING_BOLT, 0, Vec3.ZERO, 0);
        send(target, bolt);
        var chunk = target.chunkPosition();
        var chunks = level.getChunkSource().chunkMap;
        var server = level.getServer();
        var players = server.getPlayerList();
        int range = server.getScaledTrackingDistance(EntityTypes.LIGHTNING_BOLT.clientTrackingRange() * 16);
        for (var viewer : players.getPlayers()) {
            if (viewer == target || viewer.level() != level || viewer.hasDisconnected()) continue;
            int view = Math.max(2, Math.min(viewer.requestedViewDistance(), players.getViewDistance()));
            double limit = Math.min(view * 16, range);
            if (viewer.position().subtract(target.position()).horizontalDistanceSqr() <= limit * limit
                    && chunks.isChunkTracked(viewer, chunk.x(), chunk.z()))
                send(viewer, bolt);
        }
    }

    private static void send(ServerPlayer viewer, ClientboundAddEntityPacket bolt) {
        var effects = PlayerEvents.of(viewer).bolts;
        viewer.connection.send(bolt);
        // Allow the full vanilla flash sequence, then release the ID on proxies too.
        effects.flashes.addLast(new Flash(bolt.getId(), effects.ticks + 40));
    }

    void tick(ServerPlayer viewer) {
        if (flashes.isEmpty()) return;
        ticks++;
        while (!flashes.isEmpty() && flashes.getFirst().expires() == ticks) removeFirst(viewer);
    }

    void clear(ServerPlayer viewer) {
        while (!flashes.isEmpty()) removeFirst(viewer);
    }

    private void removeFirst(ServerPlayer viewer) {
        viewer.connection.send(new ClientboundRemoveEntitiesPacket(flashes.removeFirst().id()));
    }
}
