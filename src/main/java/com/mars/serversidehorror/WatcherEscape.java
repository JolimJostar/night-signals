package com.mars.serversidehorror;

import java.util.ArrayDeque;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.VecDeltaCodec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** A private, packet-only retreat. Never add the fake player to the world. */
final class WatcherEscape {
    private static final double SPEED = 5.612/20;
    private static final int HIDDEN_TICKS = 5;
    private final WatcherPath path;
    private final ServerPlayer owner, fake;
    private final ServerLevel level;
    private final VecDeltaCodec codec = new VecDeltaCodec();
    private final ArrayDeque<BlockPos> route = new ArrayDeque<>();
    private int hiddenTicks, awayTicks, cooldown, runningTicks;
    private boolean hasCover;

    WatcherEscape(ServerPlayer owner,ServerPlayer fake) {
        this.owner=owner;
        this.fake=fake;
        level=owner.level();
        path=new WatcherPath(owner);
        codec.setBase(fake.position());
    }

    // One block up or down. Rise before crossing the step and clear the lip
    // before falling. Interpolate horizontally with the same bounded stride.
    private static final double[] UP = {.42,.753,.999,1.166,1.249,1.252,1.177,1.024,1};
    private static final double[] UP_X = {.04,.10,.18,.32,.5,.67,.82,.94,1};
    private static final double[] DOWN = {0,0,0,-.08,-.23,-.46,-.77,-1};
    private Vec3 takeoff;
    private int jumpTick;

    private void sprint(boolean value) {
        if (fake.isSprinting()==value) return;
        fake.setSprinting(value);
        var data=fake.getEntityData().packDirty();
        if (data!=null) owner.connection.send(new ClientboundSetEntityDataPacket(fake.getId(),data));
    }

    private void advance() {
        var target=route.getFirst();
        var end=Vec3.atBottomCenterOf(target);
        var start=fake.position();
        if (!path.walkable(target)) { blocked(); return; }
        Vec3 delta=end.subtract(start);
        Vec3 next;
        if (takeoff==null && Math.abs(delta.y)>0.5) takeoff=start;
        if (takeoff!=null) {
            boolean up=end.y>takeoff.y;
            var heights=up ? UP : DOWN;
            double progress=up ? UP_X[jumpTick] : Math.min(1,(jumpTick+1)*SPEED);
            var point=takeoff.lerp(end,progress);
            next=new Vec3(point.x,takeoff.y+heights[jumpTick],point.z);
            if (++jumpTick==heights.length) next=end;
        } else next=delta.length()<=SPEED ? end : start.add(delta.normalize().scale(SPEED));
        if (!level.noCollision(fake,fake.getBoundingBox().move(next.subtract(start)))) {
            blocked();
            return;
        }
        if (next.equals(end)) {
            route.removeFirst();
            jumpTick=0;
            takeoff=null;
        }
        float yaw=delta.horizontalDistanceSqr()>1e-8 ?
                (float)Math.toDegrees(Math.atan2(-delta.x,delta.z)) : fake.getYRot();
        byte packed=Mth.packDegrees(yaw);
        boolean rotate=packed!=Mth.packDegrees(fake.getYHeadRot());
        sprint(true);
        var movement=codec.tryEncode(next);
        fake.setPos(next);
        fake.setYRot(yaw);
        fake.setYHeadRot(yaw);
        fake.setXRot(0);
        owner.connection.send(new ClientboundMoveEntityPacket.PosRot(fake.getId(),movement,packed,(byte)0,takeoff==null));
        if (rotate) owner.connection.send(new ClientboundRotateHeadPacket(fake,packed));
        codec.setBase(next);
        runningTicks++;
    }

    private void blocked() {
        route.clear();
        takeoff=null;
        jumpTick=0;
        cooldown=5;
        hasCover=false;
        sprint(false);
    }

    boolean tick() {
        var feet=fake.position();
        if (path.loadedTo(fake.blockPosition()) && path.concealed(feet)) {
            // Allow time for the viewer's interpolated movement to catch up.
            return ++hiddenTicks>=HIDDEN_TICKS;
        }
        hiddenTicks=0;
        // No physical cover: never blink out in front of the viewer.
        if (!hasCover && (runningTicks>=12 || route.isEmpty() && cooldown>0)
                && owner.getLookAngle().dot(feet.subtract(owner.position()))<0) {
            if (++awayTicks>=HIDDEN_TICKS) return true;
        } else awayTicks=0;
        if (cooldown>0) cooldown--;
        if (route.isEmpty() && cooldown==0) {
            hasCover=path.plan(fake.blockPosition(),route);
            cooldown=route.isEmpty() ? 20 : 4;
        }
        if (!route.isEmpty()) advance();
        else sprint(false);
        return false;
    }
}
