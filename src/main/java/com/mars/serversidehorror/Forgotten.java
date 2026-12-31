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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** A single pose shared by all viewers. Only the displays move, never the simulated contact point. */
final class Forgotten {
    private enum Joint { BODY, LEG, DRAG, ARM, BROKEN, HEAD }
    // Positions are bottom centers, in blocks. Slip is the lateral displacement during a tear.
    private record Part(Joint joint, double x, double y, double z, double width, double height,
                        double depth, Block block, int light, double slip) {}
    private static final Block DARK = Blocks.CONCRETE.black(), CLOTH = Blocks.WARPED_WART_BLOCK;
    private static final Part[] PARTS = {
        new Part(Joint.LEG, -.13,0,0, .215,.91,.245, Blocks.BLACKSTONE,2,0),
        new Part(Joint.DRAG, .125,.46,0, .215,.46,.24, DARK,0,0),
        new Part(Joint.DRAG, .152,.025,-.024, .19,.405,.22, Blocks.BLACKSTONE,1,.084),
        new Part(Joint.DRAG, .24,.12,-.06, .042,.48,.14, DARK,0,.105),
        new Part(Joint.BODY, 0,.85,0, .455,.67,.26, DARK,0,0),
        new Part(Joint.BODY, 0,1.04,0, .51,.58,.3, CLOTH,4,0),
        new Part(Joint.BODY, -.145,.927,0, .202,.12,.29, CLOTH,3,0),
        new Part(Joint.BODY, .078,.97,0, .133,.08,.28, CLOTH,3,-.04),
        new Part(Joint.BODY, -.173,1.29,.148, .074,.18,.026, DARK,0,0),
        new Part(Joint.BODY, .195,1.08,.146, .123,.085,.025, DARK,0,.065),
        new Part(Joint.BODY, -.02,1.52,0, .21,.208,.23, DARK,0,0),
        new Part(Joint.ARM, -.346,1.306,0, .197,.307,.25, CLOTH,3,0),
        new Part(Joint.ARM, -.352,.56,0, .163,.76,.21, DARK,0,0),
        new Part(Joint.BROKEN, .35,1.33,0, .193,.249,.24, CLOTH,3,0),
        new Part(Joint.BROKEN, .348,1.093,0, .164,.25,.21, Blocks.BLACKSTONE,1,0),
        new Part(Joint.BROKEN, .362,.922,.024, .144,.117,.18, DARK,0,-.09),
        new Part(Joint.BROKEN, .391,.565,0, .152,.302,.197, DARK,0,.114),
        new Part(Joint.HEAD, .012,1.691,0, .432,.1,.434, DARK,0,-.047),
        new Part(Joint.HEAD, .066,1.796,0, .583,.078,.481, DARK,0,.153),
        new Part(Joint.HEAD, -.03,1.874,0, .478,.154,.464, DARK,0,0),
        new Part(Joint.HEAD, -.108,2.03,0, .61,.072,.471, DARK,0,-.18),
        new Part(Joint.HEAD, .042,2.107,0, .474,.097,.437, DARK,0,.083),
        new Part(Joint.HEAD, .13,2.218,0, .323,.043,.32, DARK,0,-.133),
        new Part(Joint.HEAD, .326,1.978,.1, .09,.043,.071, DARK,0,.162),
        new Part(Joint.HEAD, -.39,1.82,-.085, .047,.058,.06, DARK,0,-.12),
        new Part(Joint.HEAD, -.126,1.934,.242, .042,.042,.025, Blocks.CONCRETE.white(),15,0)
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
        double phase = stride + .38*Math.sin(stride);
        double step = stopped ? 0 : Math.sin(phase);
        double bob = stopped ? .009*Math.sin(age*.15) : .018*Math.sin(2*phase);
        // A short shift, a partial recoil and a longer quiet interval. Never flash the eye.
        double tear = switch (age%94) {
            case 8,9,10,11,38,39,62,63 -> 1;
            case 12,13,42,43,66,67,68,69 -> -.56;
            default -> 0;
        };
        for (int i=0;i<COUNT;i++) {
            var b = PARTS[i];
            var axis = b.joint==Joint.HEAD ? gaze : forward;
            float yaw = (float)Math.toDegrees(Math.atan2(-axis.x,axis.z));
            double pitch = switch(b.joint) {
                case LEG -> 22*step;
                case DRAG -> -16*step+4;
                case ARM -> -10*step;
                case BROKEN -> 14*step+3*tear;
                default -> 0;
            };
            double pivot = switch(b.joint) {
                case LEG, DRAG -> .90;
                case ARM, BROKEN -> 1.54;
                default -> b.y;
            };
            // Block displays rotate around their lower corner. Swing the whole limb about its joint.
            double angle = Math.toRadians(pitch), sin = Math.sin(angle), cos = Math.cos(angle);
            double side = b.x - b.width/2 + b.slip*tear;
            double depth = b.z - b.depth/2;
            double height = pivot + (b.y-pivot)*cos - depth*sin;
            if (b.joint!=Joint.LEG && b.joint!=Joint.DRAG) height += bob;
            var pos = feet.add(axis.z*side,height,-axis.x*side)
                    .add(axis.scale((b.y-pivot)*sin+depth*cos));
            if (initial) {
                packets.add(new ClientboundAddEntityPacket(ids[i],uuids[i],pos.x,pos.y,pos.z,
                        (float)pitch,yaw,EntityTypes.BLOCK_DISPLAY,0,Vec3.ZERO,0));
                packets.add(new ClientboundSetEntityDataPacket(ids[i],List.of(
                        DataValue.create(BlockDisplayAccessor.getBlock(),b.block.defaultBlockState()),
                        DataValue.create(DisplayAccessor.getScale(),new Vector3f((float)b.width,(float)b.height,(float)b.depth)),
                        DataValue.create(DisplayAccessor.getBrightness(),new Brightness(b.light,b.light).pack()),
                        DataValue.create(DisplayAccessor.getMovementTicks(),2))));
            } else packets.add(new ClientboundTeleportEntityPacket(ids[i],
                    new PositionMoveRotation(pos,Vec3.ZERO,yaw,(float)pitch),Set.of(),false));
        }
        return new ClientboundBundlePacket(packets);
    }
}
