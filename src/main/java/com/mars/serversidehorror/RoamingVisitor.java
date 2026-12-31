package com.mars.serversidehorror;

import com.mars.serversidehorror.mixin.PlayerAccessor;
import com.mojang.datafixers.util.Pair;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.waypoints.Waypoint;

/** One unregistered visual player per visit. Only the sponsoring connection owns the TAB entry and dialogue. */
final class RoamingVisitor {
    private final EventRun run;
    private final ServerPlayer fake;
    private final List<GlobalPos> homes;
    private final boolean locator;
    private final List<Pair<EquipmentSlot, ItemStack>> gear;
    private final Set<ServerPlayer> viewers = new HashSet<>(), marked = new HashSet<>();
    private final RandomSource random = RandomSource.create();
    private final VecDeltaCodec codec = new VecDeltaCodec();
    private final VisitorRoute route = new VisitorRoute();
    private ServerLevel level;
    private BlockPos home, previous;
    private ChestView lid;
    private int pause, retry, leaving;
    private ServerPlayer attacker;

    static RoamingVisitor create(EventRun run, ServerPlayer fake, boolean locator) {
        var privacy = Settings.current().privacy;
        if (!privacy.rememberLocations()) return null;
        var server = run.player.level().getServer();
        String name = fake.getScoreboardName();
        UUID source = privacy.useRememberedSkins() ? ProfileStore.of(server).known(name).map(p -> p.id()).orElse(null) : null;
        if (source == null) for (var p : Profiles.seenProfiles(server))
            if (p.name().equalsIgnoreCase(name)) { source = p.id(); break; }
        if (source == null || server.getPlayerList().getPlayer(source) != null) return null;
        var profile = PlayerMemory.of(server).get(source);
        if (profile == null) return null;
        var homes = new ArrayList<GlobalPos>();
        profile.logout().ifPresent(p -> homes.add(GlobalPos.of(p.dimension(), BlockPos.containing(p.position()))));
        profile.respawn().ifPresent(p -> homes.add(p.respawnData().globalPos()));
        if (homes.isEmpty()) return null;
        return new RoamingVisitor(run, fake, homes, locator,
                privacy.readPlayerFiles() ? VisualGear.savedGear(server, source) : List.of());
    }

    private RoamingVisitor(EventRun run, ServerPlayer fake, List<GlobalPos> homes, boolean locator,
                           List<Pair<EquipmentSlot, ItemStack>> gear) {
        this.run = run;
        this.fake = fake;
        this.homes = homes;
        this.locator = locator;
        this.gear = gear;
        fake.getEntityData().set(PlayerAccessor.getDataPlayerModeCustomisation(), (byte)255);
    }

    boolean departing() { return leaving > 0; }

    boolean named(String name) { return fake.getScoreboardName().equalsIgnoreCase(name); }

    private boolean place() {
        if (retry-- > 0) return false;
        retry = 39;
        var server = run.player.level().getServer();
        for (var anchor : homes) {
            var world = server.getLevel(anchor.dimension());
            if (world == null || !world.isLoaded(anchor.pos())
                    || EventPolicy.blocked(run.id, run.cause, world) != null) continue;
            for (var pos : BlockPos.withinManhattan(anchor.pos(), 4)) {
                if (run.scans.reserve(4) != 4) return false;
                if (!SafeFooting.clear(world, pos) || TravelSafety.occupied(world, pos, pos.above())) continue;
                home = anchor.pos();
                level = world;
                fake.setPos(Vec3.atBottomCenterOf(pos));
                codec.setBase(fake.position());
                route.steps.clear();
                route.interest = previous = null;
                pause = 10;
                return true;
            }
        }
        return false;
    }

    private boolean tracks(ServerPlayer p) {
        var chunk = fake.chunkPosition();
        return p.level() == level && p.connection != null && !p.hasDisconnected()
                && level.getChunkSource().chunkMap.isChunkTracked(p, chunk.x(), chunk.z());
    }

    private void show(ServerPlayer p) {
        if (p != run.player) {
            fake.connection = p.connection;
            try {
                p.connection.send(new ClientboundPlayerInfoUpdatePacket(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER, fake));
            } finally { fake.connection = null; }
        }
        p.connection.send(new ClientboundAddEntityPacket(fake.getId(), fake.getUUID(), fake.getX(), fake.getY(),
                fake.getZ(), fake.getXRot(), fake.getYRot(), EntityTypes.PLAYER, 0, Vec3.ZERO, fake.getYRot()));
        var data = fake.getEntityData().getNonDefaultValues();
        if (data != null) p.connection.send(new ClientboundSetEntityDataPacket(fake.getId(), data));
        if (!gear.isEmpty()) p.connection.send(new ClientboundSetEquipmentPacket(fake.getId(), gear));
        if (lid != null) lid.show(p, true, false);
    }

    private void hide(ServerPlayer p) {
        boolean marker = marked.remove(p);
        if (p.connection == null || p.hasDisconnected()) return;
        if (marker) p.connection.send(ClientboundTrackedWaypointPacket.removeWaypoint(fake.getUUID()));
        if (p.level() == level) {
            if (lid != null) lid.show(p, false, false);
            p.connection.send(new ClientboundRemoveEntitiesPacket(fake.getId()));
        }
        if (p != run.player) p.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(fake.getUUID())));
    }

    private void audience(Vec3 before, float yaw, float pitch) {
        viewers.removeIf(p -> {
            if (tracks(p) && level.getServer().getPlayerList().getPlayers().contains(p)) return false;
            hide(p);
            return true;
        });
        var movement = codec.tryEncode(fake.position());
        boolean moved = !before.equals(fake.position());
        boolean turned = yaw != fake.getYRot() || pitch != fake.getXRot();
        for (var p : level.getServer().getPlayerList().getPlayers()) {
            if (!tracks(p)) continue;
            if (viewers.add(p)) show(p);
            else if (moved || turned) {
                byte body = Mth.packDegrees(fake.getYRot()), tilt = Mth.packDegrees(fake.getXRot());
                if (moved) p.connection.send(new ClientboundMoveEntityPacket.PosRot(fake.getId(), movement, body, tilt, true));
                else p.connection.send(new ClientboundMoveEntityPacket.Rot(fake.getId(), body, tilt, true));
                p.connection.send(new ClientboundRotateHeadPacket(fake, body));
            }
            if (locator && level.getGameRules().get(GameRules.LOCATOR_BAR) && p.isReceivingWaypoints()
                    && p.position().distanceTo(fake.position()) <= p.getAttributeValue(Attributes.WAYPOINT_RECEIVE_RANGE)) {
                if (marked.add(p)) p.connection.send(ClientboundTrackedWaypointPacket.addWaypointPosition(
                        fake.getUUID(), new Waypoint.Icon(), fake.blockPosition()));
                else if (!fake.blockPosition().equals(BlockPos.containing(before)))
                    p.connection.send(ClientboundTrackedWaypointPacket.updateWaypointPosition(
                            fake.getUUID(), new Waypoint.Icon(), fake.blockPosition()));
            } else if (marked.remove(p)) p.connection.send(ClientboundTrackedWaypointPacket.removeWaypoint(fake.getUUID()));
        }
        codec.setBase(fake.position());
    }

    boolean attack(ServerPlayer p, int id) {
        if (fake.getId() != id || !viewers.contains(p) || !tracks(p)) return false;
        if (!p.isSpectator() && p.isAlive() && p.isWithinEntityInteractionRange(fake, 1.0)) hit(p);
        return true;
    }

    private void hit(ServerPlayer p) {
        if (leaving > 0) return;
        attacker = p;
        leaving = random.nextInt(20, 41);
        close();
    }

    private void face(Vec3 aim) {
        fake.setYRot((float)Math.toDegrees(Math.atan2(-aim.x, aim.z)));
        fake.setYHeadRot(fake.getYRot());
        fake.setXRot((float)-Math.toDegrees(Math.atan2(aim.y, aim.horizontalDistance())));
    }

    private void close() {
        if (lid != null) {
            boolean sound = lid.equals(ChestView.find(level, lid.pos()));
            for (var p : viewers) if (p.level() == level && !p.hasDisconnected()) lid.show(p, false, sound);
            lid = null;
        }
    }

    private void wander() {
        if (lid != null && !lid.equals(ChestView.find(level, lid.pos()))) close();
        if (pause > 0) {
            if (--pause == 0) close();
            return;
        }
        if (route.steps.isEmpty() && route.interest == null)
            route.choose(level, home, fake.blockPosition(), previous, random, run.scans);
        if (!route.steps.isEmpty()) {
            var next = route.steps.getFirst();
            if (!SafeFooting.clear(level, next)) {
                route.steps.clear();
                route.interest = null;
                pause = 10;
                return;
            }
            Vec3 end = Vec3.atBottomCenterOf(next), delta = end.subtract(fake.position());
            face(delta);
            if (delta.length() <= 0.15) {
                fake.setPos(end);
                route.steps.remove();
                if (route.steps.isEmpty() && route.interest == null) {
                    pause = random.nextInt(20, 70);
                    previous = null;
                }
            } else fake.setPos(fake.position().add(delta.normalize().scale(0.15)));
            return;
        }
        previous = route.interest;
        route.interest = null;
        pause = random.nextInt(45, 121);
        if (previous == null || !level.isLoaded(previous) || !VisitorRoute.station(level.getBlockState(previous))) return;
        face(Vec3.atCenterOf(previous).subtract(fake.getEyePosition()));
        lid = ChestView.find(level, previous);
        if (lid != null) for (var p : viewers) if (tracks(p)) lid.show(p, true, true);
    }

    boolean tick() {
        if (level != null && (!SafeFooting.clear(level, fake.blockPosition())
                || EventPolicy.blocked(run.id, run.cause, level) != null)) stop();
        if (level == null && (leaving > 0 || !place())) return leaving > 0;
        var before = fake.position();
        float yaw = fake.getYRot(), pitch = fake.getXRot();
        if (leaving == 0 && !viewers.isEmpty()) {
            var box = fake.getBoundingBox().inflate(0.1);
            for (var shot : level.getEntitiesOfClass(Projectile.class, box.inflate(8))) {
                if (shot.getOwner() instanceof ServerPlayer p && viewers.contains(p) && !p.isSpectator()
                        && !shot.oldPosition().equals(shot.position()) && box.clip(shot.oldPosition(), shot.position()).isPresent()) {
                    hit(p);
                    break;
                }
            }
        }
        if (leaving > 0) {
            if (attacker.level() == level) face(attacker.getEyePosition().subtract(fake.getEyePosition()));
            if (--leaving == 0) return true;
        } else if (!viewers.isEmpty()) wander();
        audience(before, yaw, pitch);
        return false;
    }

    void stop() {
        viewers.forEach(this::hide);
        viewers.clear();
        lid = null;
        level = null;
    }
}
