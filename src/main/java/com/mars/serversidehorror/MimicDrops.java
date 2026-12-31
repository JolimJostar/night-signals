package com.mars.serversidehorror;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundTakeItemEntityPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** Viewer-only item simulation. Keep packet IDs for cleanup, even after a pickup or an aborted trace. */
final class MimicDrops {
    private final EventRun run;
    private final ServerPlayer copy;
    private final Vec3 forward;
    private final List<ItemEntity> drops;
    private final int[] ids;

    MimicDrops(EventRun run, ServerPlayer copy, Vec3 forward, List<ItemStack> items) {
        this.run = run;
        this.copy = copy;
        this.forward = forward;
        drops = new ArrayList<>(items.size());
        ids = new int[items.size()];
        var owner = run.player;
        // Use vanilla's death toss on the unregistered double. Never call dropAll or addFreshEntity.
        copy.setPos(owner.getX(), owner.getEyeY() - copy.getEyeHeight(), owner.getZ());
        copy.getRandom().setSeed(run.random.nextLong());
        for (int i = 0; i < items.size(); i++) {
            var drop = copy.createItemStackToDrop(VisualGear.display(items.get(i)), true, false);
            drops.add(drop);
            ids[i] = drop.getId();
        }
    }

    void show() {
        var connection = run.player.connection;
        for (var drop : drops) {
            connection.send(new ClientboundAddEntityPacket(drop.getId(), drop.getUUID(), drop.getX(), drop.getY(),
                    drop.getZ(), 0, 0, EntityTypes.ITEM, 0, drop.getDeltaMovement(), 0));
            connection.send(new ClientboundSetEntityDataPacket(drop.getId(), drop.getEntityData().getNonDefaultValues()));
        }
        drops.removeIf(drop -> drop.getDeltaMovement().dot(forward) <= 0);
    }

    void tick() {
        if (!drops.isEmpty()) drops.removeIf(this::advance);
    }

    void remove() {
        run.player.connection.send(new ClientboundRemoveEntitiesPacket(ids));
    }

    // The client simulates these items. Mirror dry movement for pickup checks without ticking real
    // entities, merging them with world drops or applying pressure plate and block effects.
    private boolean advance(ItemEntity drop) {
        var owner = run.player;
        var level = owner.level();
        var pos = drop.blockPosition();
        if (!run.scans.take() || !LoadedTerrain.area(level, pos.getX()-2, pos.getZ()-2, pos.getX()+2, pos.getZ()+2)
                || !level.getFluidState(pos).isEmpty()) return true;
        var velocity = drop.getDeltaMovement().add(0, -drop.getGravity(), 0);
        var delta = Entity.collideBoundingBox(drop, velocity, drop.getBoundingBox(), level, List.of());
        drop.setPos(drop.position().add(delta));
        boolean landed = velocity.y < 0 && delta.y != velocity.y;
        float drag = .98f;
        if (landed) drag *= level.getBlockState(drop.getBlockPosBelowThatAffectsMyMovement()).getBlock().getFriction();
        drop.setDeltaMovement(delta.x == velocity.x ? velocity.x * drag : 0,
                delta.y == velocity.y ? velocity.y * .98f : 0, delta.z == velocity.z ? velocity.z * drag : 0);

        // The private scene allows pickup on landing so the runner can collect items mid-stride.
        if (!landed || drop.position().subtract(owner.position()).dot(forward) <= 0
                || !withinReach(copy, drop) || !run.scans.canTrace(1)) return false;
        run.scans.chargeRay();
        if (!copy.hasLineOfSight(drop)) return false;
        owner.connection.send(new ClientboundTakeItemEntityPacket(drop.getId(), copy.getId(), drop.getItem().getCount()));
        return true;
    }

    // Match the standing pickup box in Player.aiStep.
    static boolean withinReach(ServerPlayer player, ItemEntity drop) {
        return player.getBoundingBox().inflate(1, .5, 1).intersects(drop.getBoundingBox());
    }
}
