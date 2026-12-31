package com.mars.serversidehorror;

import com.mars.serversidehorror.mixin.PlayerAccessor;
import com.mojang.authlib.GameProfile;
import com.mojang.datafixers.util.Pair;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.*;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** Shared packet construction. The requesting event owns its search and its lifetime. */
final class Apparitions {
    record WatcherResult(boolean spawned,String message) {
        static WatcherResult failed(String why) { return new WatcherResult(false,why); }
    }

    static WatcherResult spawn(EventRun run, String name, int radius, WatcherReveal.Kind requested,
                               Watcher.Search search, WatcherSession session) {
        var target = run.player;
        var options = run.id.options(WatcherOptions.class);
        boolean hideNameTag = options.hideNameTag();
        MinecraftServer server = target.level().getServer();
        if (server == null) return WatcherResult.failed("The world is unavailable.");
        ServerLevel level = target.level();
        if (name != null && (name.isBlank() || name.length() > 16))
            return WatcherResult.failed("Use a name of 1 to 16 characters.");
        var site = Watcher.find(target, radius, requested, search, options);
        if (site.plan()==null) return WatcherResult.failed(site.reason());
        var appearance = WatcherAppearance.choose(ProfileStore.of(server), target, name, options).orElse(null);
        if (appearance == null) return WatcherResult.failed("No eligible player skin is available.");
        GameProfile profile = appearance.profile();
        // Name-based teams must never hide a real player or another watcher.
        if (hideNameTag) profile = new GameProfile(profile.id(),
                "ns" + profile.id().toString().replace("-", "").substring(0,14), profile.properties());
        ServerPlayer fake = new ServerPlayer(server, level, profile, ClientInformation.createDefault());
        fake.getEntityData().set(PlayerAccessor.getDataPlayerModeCustomisation(), (byte)255);

        position(target, fake, site.plan().start());
        if (!level.noCollision(fake,fake.getBoundingBox())) return WatcherResult.failed("The hiding spot is occupied.");
        session.watch(run, fake, hideNameTag, site.plan(), search);
        showWatcher(target,fake,appearance);
        run.start();
        return new WatcherResult(true,Text.pick("Watcher spawned. Using ", "Наблюдатель появился. Режим: ") + Text.tr(site.plan().kind().command()) + ".");
    }

    private static void position(ServerPlayer target, ServerPlayer fake, BlockPos p) {
        double x = p.getX() + 0.5, y = p.getY(), z = p.getZ() + 0.5;

        // face target
        double dx = target.getX() - x;
        double dy = target.getY() - y;
        double dz = target.getZ() - z;
        double dHoriz = Math.sqrt(dx * dx + dz * dz);

        float xRot = Mth.wrapDegrees((float)(-(Mth.atan2(dy, dHoriz) * 180.0F / Math.PI)));
        float yRot = Mth.wrapDegrees((float)(Mth.atan2(dz, dx) * 180.0F / Math.PI) - 90.0F);

        fake.absSnapTo(x, y, z);
        fake.setXRot(xRot);
        fake.setYRot(yRot);
        fake.setYHeadRot(yRot);
    }

    // The chain owns this short appearance. Reuse the guest's listed UUID and never add a world entity.
    static Visitors.Glimpse glimpse(EventRun run, ServerPlayer fake) {
        var owner = run.player;
        var name = fake.getScoreboardName();
        if (WatcherAppearance.excluded(name) || !ScanBudget.watcher()) return null;
        var options = WatcherOptions.GLIMPSE;
        var site = Watcher.find(owner, options.radius(), WatcherReveal.Kind.STEP, new Watcher.Search(), options);
        if (site.plan() == null) return null;
        var appearance = WatcherAppearance.choose(ProfileStore.of(owner.level().getServer()), owner, name, options).orElse(null);
        if (appearance == null) return null;
        position(owner, fake, site.plan().start());
        if (!owner.level().noCollision(fake, fake.getBoundingBox())) return null;
        fake.getEntityData().set(PlayerAccessor.getDataPlayerModeCustomisation(), (byte)255);
        var watcher = new Watcher(options, run.random);
        watcher.silentRoute = true;
        watcher.reveal = new WatcherReveal(owner, site.plan(), options);
        showBody(owner, fake, appearance);
        return () -> watcher.expired(owner, fake);
    }

    static AttackLookout lookout(EventRun run) {
        var owner = run.player;
        var options = WatcherOptions.ARCHER;
        int radius = Math.min(options.radius(), Settings.current().limits.maxRadius());
        if (radius < options.minDistance() || !ScanBudget.watcher()) return null;
        var plan = Watcher.find(owner, radius, WatcherReveal.Kind.STEP, new Watcher.Search(), options).plan();
        if (plan == null) return null;
        var level = owner.level();
        var appearance = WatcherAppearance.choose(ProfileStore.of(level.getServer()), owner, null, options).orElse(null);
        if (appearance == null) return null;
        var skin = appearance.profile();
        var profile = new GameProfile(skin.id(), "ns" + skin.id().toString().replace("-", "").substring(0,14),
                skin.properties());
        var fake = new ServerPlayer(level.getServer(), level, profile, ClientInformation.createDefault()) {
            // Only animate the viewer's copy. Real item use would also emit world vibrations.
            void draw(boolean using) {
                setLivingEntityFlag(LIVING_ENTITY_FLAG_IS_USING, using);
                var data = getEntityData().packDirty();
                if (data != null) owner.connection.send(new ClientboundSetEntityDataPacket(getId(), data));
            }
        };
        position(owner, fake, plan.start());
        if (!level.noCollision(fake, fake.getBoundingBox())) return null;
        fake.getEntityData().set(PlayerAccessor.getDataPlayerModeCustomisation(), (byte)255);
        var watcher = new Watcher(options, run.random);
        watcher.silentRoute = true;
        watcher.reveal = new WatcherReveal(owner, plan, options);
        watcher.hideName(owner, fake);
        showWatcher(owner, fake, appearance);
        // Remote clients start their use timer from the item already equipped in the indicated hand.
        owner.connection.send(new ClientboundSetEquipmentPacket(fake.getId(),
                List.of(Pair.of(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW)))));
        fake.draw(true);
        return new AttackLookout() {
            // Draw for a full second while hidden. Hold aim for eight ticks once fully exposed.
            private int drawing = 20, aiming, followThrough = -1;

            public boolean expired() {
                if (!level.isLoaded(fake.blockPosition())) return true;
                if (drawing > 0 && fake.distanceToSqr(owner) > options.flightRadius() * options.flightRadius()) {
                    drawing--;
                    return false;
                }
                drawing = 0;
                if (followThrough == 0) return watcher.retreat(owner, fake);
                if (followThrough > 0) followThrough--;
                if (watcher.expired(owner, fake)) return true;
                if (watcher.standing() && fake.isUsingItem()) {
                    watcher.aim(owner, fake);
                    aiming++;
                } else if (!watcher.standing() && watcher.reveal == null && fake.isUsingItem()) fake.draw(false);
                return false;
            }

            public boolean noticed() { return watcher.noticed(); }
            public Vec3 eyes() { return fake.getEyePosition(); }
            public Vec3 firingPoint() { return watcher.standing() && aiming >= 8 ? eyes() : null; }
            public void releaseBow() {
                fake.draw(false);
                followThrough = 6;
            }
            public void remove() { watcher.remove(owner, fake); }
        };
    }

    private static void showWatcher(ServerPlayer target,ServerPlayer fake,WatcherAppearance.Sample appearance) {
        // 26.3 reads connection latency while creating the player-info packet.
        fake.connection = target.connection;
        ClientboundPlayerInfoUpdatePacket info;
        try {
            info = new ClientboundPlayerInfoUpdatePacket(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER, fake);
        } finally {
            fake.connection = null;
        }
        target.connection.send(info);
        showBody(target, fake, appearance);
    }

    private static void showBody(ServerPlayer target, ServerPlayer fake, WatcherAppearance.Sample appearance) {
        target.connection.send(new ClientboundAddEntityPacket(fake.getId(), fake.getUUID(), fake.getX(),fake.getY(),fake.getZ(),
                fake.getXRot(),fake.getYRot(),EntityTypes.PLAYER,0,Vec3.ZERO,fake.getYRot()));

        List<SynchedEntityData.DataValue<?>> values = fake.getEntityData().getNonDefaultValues();
        if (values != null && !values.isEmpty()) {
            target.connection.send(new ClientboundSetEntityDataPacket(fake.getId(), values));
        }

        if (!appearance.gear().isEmpty())
            target.connection.send(new ClientboundSetEquipmentPacket(fake.getId(),appearance.gear()));
        byte headYawPacked = (byte) Mth.floor(fake.getYHeadRot() * 256.0F / 360.0F);
        target.connection.send(new ClientboundRotateHeadPacket(fake, headYawPacked));
    }

}
