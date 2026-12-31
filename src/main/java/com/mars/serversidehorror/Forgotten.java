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
    // Bottom centers in blocks. Only the fractured head and forearm slip sideways.
    private record Part(Joint joint, double x, double y, double z, double width, double height,
                        double depth, double slip) {}
    private static final Part[] PARTS = {
        new Part(Joint.BODY, 0,.94,0, .58,1,.33,0),
        new Part(Joint.LEFT_LEG, -.145,0,0, .24,.97,.29,0),
        new Part(Joint.RIGHT_LEG, .145,0,0, .24,.97,.29,0),
        new Part(Joint.LEFT_ARM, -.38,.77,0, .19,1.14,.23,0),
        new Part(Joint.RIGHT_ARM, .38,1.298,0, .19,.612,.23,0),
        new Part(Joint.RIGHT_ARM, .38,1.126,0, .19,.118,.23,-.09),
        new Part(Joint.RIGHT_ARM, .38,.77,0, .19,.302,.23,.114),
        new Part(Joint.HEAD, .012,1.93,0, .432,.1,.434,-.047),
        new Part(Joint.HEAD, .066,2.035,0, .583,.078,.481,.153),
        new Part(Joint.HEAD, -.03,2.113,0, .478,.154,.464,0),
        new Part(Joint.HEAD, -.108,2.269,0, .61,.072,.471,-.18),
        new Part(Joint.HEAD, .042,2.346,0, .474,.097,.437,.083),
        new Part(Joint.HEAD, .13,2.457,0, .323,.043,.32,-.133),
        new Part(Joint.HEAD, .326,2.217,.1, .09,.043,.071,.162),
        new Part(Joint.HEAD, -.39,2.059,-.085, .047,.058,.06,-.12),
        new Part(Joint.EYE, -.126,2.173,.242, .042,.042,.025,0)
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
    ClientboundBundlePacket frame(Vec3 feet, Vec3 forward, Vec3 target, double stride, int age,
                                  boolean stopped, boolean initial) {
        var packets = new ArrayList<Packet<? super ClientGamePacketListener>>(initial ? 2*COUNT : COUNT);
        var delta = target.subtract(feet).multiply(1,0,1);
        var gaze = delta.lengthSqr()>.001 ? delta.normalize() : forward;
        // The original pursuit slid rigid limbs in opposing pairs without foot lift or body bob.
        double swing = stopped ? 0 : Math.sin(stride)*.15;
        // A short shift, a partial recoil and a longer quiet interval. Never flash the eye.
        double tear = switch (age%94) {
            case 8,9,10,11,38,39,62,63 -> 1;
            case 12,13,42,43,66,67,68,69 -> -.56;
            default -> 0;
        };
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
            double side = b.x - b.width/2 + b.slip*tear;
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
