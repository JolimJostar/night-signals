package com.mars.serversidehorror;

import java.util.List;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.Team;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;

/** A fake player seen by just one viewer. */
final class Watcher {
    private final WatcherOptions options;
    private final int lifetime;
    private int remaining, focus, reaction;
    private boolean shot;
    private int crossing = -1, glance, strides;

    void passing(int roll) {
        crossing = roll;
        reveal.passingSpeed = roll >= 55 && roll < 85 ? 5.6 : 3.4;
    }

    Watcher(WatcherOptions options, net.minecraft.util.RandomSource random) {
        this.options = options;
        lifetime = options.lifetime().roll(random::nextInt);
        remaining = lifetime;
    }

    static boolean inFocus(Vec3 look, Vec3 offset, WatcherOptions options) {
        return look.dot(offset) >= Math.cos(Math.toRadians(options.focusDegrees())) * offset.length();
    }

    private WatcherEscape escape;
    boolean silentRoute;
    WatcherReveal reveal;
    private PlayerTeam team;

    boolean noticed() { return focus >= options.focusTicks(); }
    boolean standing() { return reveal == null && escape == null; }

    void hideName(ServerPlayer owner, ServerPlayer fake) {
        var board = new Scoreboard();
        var team = board.addPlayerTeam("ns" + fake.getId());
        team.setNameTagVisibility(Team.Visibility.NEVER);
        board.addPlayerToTeam(fake.getScoreboardName(), team);
        this.team = team;
        owner.connection.send(ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(team, true));
    }

    void remove(ServerPlayer owner, ServerPlayer fake) {
        owner.connection.send(new ClientboundRemoveEntitiesPacket(fake.getId()));
        owner.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(fake.getUUID())));
        if (team != null)
            owner.connection.send(ClientboundSetPlayerTeamPacket.createRemovePacket(team));
    }

    boolean expired(ServerPlayer owner, ServerPlayer fake) {
        if (!owner.level().isLoaded(fake.blockPosition())) return true;
        if (crossing >= 0) {
            if (++strides >= (escape != null ? 4 : crossing >= 55 && crossing < 85 ? 6 : 9) && glance == 0) {
                strides = 0;
                StepAudio.play(owner, fake.blockPosition().below(), fake.getX(),fake.getY(),fake.getZ(),.85f,1);
            }
            if (escape == null && (owner.distanceToSqr(fake)<144 || owner.level().players().stream().anyMatch(p ->
                    !p.isSpectator() && p.distanceToSqr(fake) < 144))) return flee(owner,fake);
            if (escape == null && crossing >= 85 && (glance > 0 || owner.hasLineOfSight(fake))) {
                if (glance == 0) { glance = 17; strides = 0; }
                aim(owner,fake);
                if (--glance == 0) { crossing = 0; strides = 0; }
                return false;
            }
        }
        if (escape!=null) return escape.tick();
        Vec3 offset = fake.getEyePosition().subtract(owner.getEyePosition());
        double distance = offset.length();
        if (distance>64) return true;
        if (!shot && fake.position().distanceToSqr(owner.position())<=options.flightRadius()*options.flightRadius()
                && (reveal==null || !reveal.finishDoorway())) return flee(owner,fake);
        if (reveal!=null) {
            var result=reveal.tick(owner,fake);
            if (result==WatcherReveal.Result.WALKING) return false;
            reveal=null;
            if (result==WatcherReveal.Result.FLEE) return flee(owner,fake);
            track(owner,fake,offset);
            return false;
        }
        if (reaction>0) return (shot || --reaction==0) && flee(owner,fake);
        if (!shot && --remaining<=0) {
            // A collision ray can hit glass or hide only the eyes. Let the
            // escape check the full silhouette for a watcher still in front.
            if (owner.getLookAngle().dot(offset)<0) return true;
            reaction=options.reactionTicks();
            return false;
        }
        boolean visible = owner.hasLineOfSight(fake);
        if (visible && inFocus(owner.getLookAngle(),offset,options)) {
            if (++focus>=options.focusTicks()) {
                if (shot) return flee(owner,fake);
                reaction=options.reactionTicks();
            }
        } else focus=0;
        if (shot && --remaining<=0) return true;
        if (visible && remaining%2==0 && !fake.isUsingItem()) track(owner,fake,offset);
        return false;
    }

    private boolean flee(ServerPlayer owner,ServerPlayer fake) {
        reveal=null;
        glance=0;
        escape=new WatcherEscape(owner,fake,options,!silentRoute);
        return escape.tick();
    }

    // Give the shooter its full lifetime after release. Keep any gaze already earned during aim.
    void bowReleased() {
        shot = true;
        remaining = lifetime;
    }

    void aim(ServerPlayer owner, ServerPlayer fake) {
        track(owner, fake, fake.getEyePosition().subtract(owner.getEyePosition()));
    }

    private void track(ServerPlayer owner, ServerPlayer fake, Vec3 offset) {
        float yaw = (float)Math.toDegrees(Math.atan2(offset.x,-offset.z));
        float pitch = (float)Math.toDegrees(Math.atan2(offset.y,offset.horizontalDistance()));
        boolean drawing = fake.isUsingItem();
        float head = Mth.approachDegrees(fake.getYHeadRot(),yaw,drawing ? 25 : 15);
        float tilt = Mth.approach(fake.getXRot(),pitch,10);
        // Turn the shoulders only when needed to stay within a natural neck angle.
        float twist = Mth.wrapDegrees(head-fake.getYRot());
        float body = drawing ? head : fake.getYRot()+twist-Mth.clamp(twist,-60f,60f);
        byte bodyByte = Mth.packDegrees(body), tiltByte = Mth.packDegrees(tilt), headByte = Mth.packDegrees(head);
        if (bodyByte!=Mth.packDegrees(fake.getYRot()) || tiltByte!=Mth.packDegrees(fake.getXRot()))
            owner.connection.send(new ClientboundMoveEntityPacket.Rot(fake.getId(),bodyByte,tiltByte,true));
        if (headByte!=Mth.packDegrees(fake.getYHeadRot()))
            owner.connection.send(new ClientboundRotateHeadPacket(fake,headByte));
        fake.setYRot(body);
        fake.setXRot(tilt);
        fake.setYHeadRot(head);
    }
}
