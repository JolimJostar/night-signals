package com.mars.serversidehorror;

import com.mars.serversidehorror.mixin.BlockDisplayAccessor;
import com.mars.serversidehorror.mixin.DisplayAccessor;
import java.util.*;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.network.syncher.SynchedEntityData.DataValue;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Brightness;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** A single pose shared by all viewers. Only the displays move, never the simulated contact point. */
final class Forgotten {
    private enum Joint { BODY, LEFT_LEG, RIGHT_LEG, LEFT_ARM, RIGHT_ARM, HEAD, EYE }
    // Bottom centers in blocks. The narrow displaced strips are fixed to their parent
    // joint, so they follow the pose without any independent motion or flicker.
    private record Part(Joint joint, double x, double y, double z, double width, double height, double depth) {}
    private static final Part[] PARTS = {
        new Part(Joint.BODY, 0,.94,0, .58,1,.33),
        new Part(Joint.LEFT_LEG, -.145,0,0, .24,.97,.29),
        new Part(Joint.RIGHT_LEG, .145,0,0, .24,.97,.29),
        new Part(Joint.LEFT_ARM, -.38,.77,0, .19,1.14,.23),
        new Part(Joint.RIGHT_ARM, .38,.77,0, .19,.18,.23),
        new Part(Joint.RIGHT_ARM, .425,.95,0, .19,.045,.23),
        new Part(Joint.RIGHT_ARM, .38,.995,0, .19,.915,.23),
        new Part(Joint.HEAD, 0,1.93,0, .56,.105,.54),
        new Part(Joint.HEAD, .04,2.035,0, .56,.035,.54),
        new Part(Joint.HEAD, 0,2.07,0, .56,.23,.54),
        new Part(Joint.HEAD, -.0625,2.30,0, .56,.06,.54),
        new Part(Joint.HEAD, 0,2.36,0, .56,.14,.54),
        new Part(Joint.EYE, -.126,2.173,.28, .042,.042,.025)
    };
    static final int COUNT = PARTS.length;
    private final int[] ids = new int[COUNT];
    private final UUID[] uuids = new UUID[COUNT];

    Forgotten(ServerLevel world) {
        for (int i=0;i<COUNT;i++) {
            ids[i] = world.getNextEntityId();
            uuids[i] = UUID.randomUUID();
        }
    }

    int crackId() { return ids[0]; }
    ClientboundRemoveEntitiesPacket remove() { return new ClientboundRemoveEntitiesPacket(ids); }

    // Keep the eye facing the pursued player even while walking around a corner.
    ClientboundBundlePacket frame(Vec3 feet, Vec3 forward, Vec3 target, double stride,
                                  boolean stopped, boolean initial) {
        var packets = new ArrayList<Packet<? super ClientGamePacketListener>>(initial ? 2*COUNT : COUNT);
        var delta = target.subtract(feet).multiply(1,0,1);
        var gaze = delta.lengthSqr()>.001 ? delta.normalize() : forward;
        // The original pursuit slid rigid limbs in opposing pairs without foot lift or body bob.
        double swing = stopped ? 0 : Math.sin(stride)*.15;
        for (int i=0;i<COUNT;i++) {
            var b = PARTS[i];
            boolean eye = b.joint==Joint.EYE;
            var axis = eye || b.joint==Joint.HEAD ? gaze : forward;
            float yaw = (float)Math.toDegrees(Math.atan2(-axis.x,axis.z));
            double walk = switch (b.joint) {
                case LEFT_ARM, RIGHT_LEG -> swing;
                case RIGHT_ARM, LEFT_LEG -> -swing;
                default -> 0;
            };
            double side = b.x - b.width/2;
            var pos = feet.add(axis.z*side,b.y,-axis.x*side).add(axis.scale(walk+b.z-b.depth/2));
            if (initial) {
                packets.add(new ClientboundAddEntityPacket(ids[i],uuids[i],pos.x,pos.y,pos.z,
                        0,yaw,EntityTypes.BLOCK_DISPLAY,0,Vec3.ZERO,0));
                packets.add(new ClientboundSetEntityDataPacket(ids[i],List.of(
                        DataValue.create(BlockDisplayAccessor.getBlock(),
                                (eye ? Blocks.CONCRETE.white() : Blocks.CONCRETE.black()).defaultBlockState()),
                        DataValue.create(DisplayAccessor.getScale(),new Vector3f((float)b.width,(float)b.height,(float)b.depth)),
                        DataValue.create(DisplayAccessor.getBrightness(),eye ? new Brightness(15,15).pack() : 0),
                        DataValue.create(DisplayAccessor.getMovementTicks(),2))));
            } else packets.add(new ClientboundTeleportEntityPacket(ids[i],
                    new PositionMoveRotation(pos,Vec3.ZERO,yaw,0),Set.of(),false));
        }
        return new ClientboundBundlePacket(packets);
    }
}
