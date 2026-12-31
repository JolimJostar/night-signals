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
    private enum Joint { BODY, LEFT_LEG, RIGHT_LEG, LEFT_ARM, RIGHT_ARM, HEAD, EYE }
    // Bottom centers in blocks. All three eyes stay fixed to the head.
    private record Part(Joint joint, double x, double y, double z, double width, double height, double depth, Block block) {
        Part(Joint joint, double x, double y, double z, double width, double height, double depth) {
            this(joint,x,y,z,width,height,depth,Blocks.CONCRETE.black());
        }
    }

    private record Eye(double x, double y, double pixel) {
        private static final String[] RING = {
            "...ggG...",
            ".gG...W..",
            ".G....WW.",
            "G..W...Wg",
            "G......Wg",
            ".G....WW.",
            "..GGWWW..",
            "....G...."
        };

        // Build once per design. Adjacent pixels of one shade share a display.
        void appendTo(List<Part> parts) {
            for (int row=0; row<RING.length; row++) {
                String line = RING[row];
                for (int start=0, end; start<line.length(); start=end) {
                    char shade = line.charAt(start);
                    end = start+1;
                    while (end<line.length() && line.charAt(end)==shade) end++;
                    if (shade=='.') continue;
                    Block block = switch (shade) {
                        case 'g' -> Blocks.CONCRETE.gray();
                        case 'G' -> Blocks.CONCRETE.lightGray();
                        case 'W' -> Blocks.CONCRETE.white();
                        default -> throw new IllegalStateException("Unknown eye shade " + shade);
                    };
                    double center = x + pixel*(start+end-line.length())/2;
                    double bottom = y + pixel*(RING.length/2.0-1-row);
                    parts.add(new Part(Joint.EYE,center,bottom,.281,pixel*(end-start),pixel,.012,block));
                }
            }
        }
    }

    enum Face {
        CLUSTER(new Eye(-.100,2.193,.022), new Eye(.107,2.290,.015), new Eye(.096,2.118,.012)),
        IVORY(new Eye(-.078,2.193,.022));

        private final Part[] parts;

        Face(Eye... eyes) {
            var model = new ArrayList<>(List.of(
                new Part(Joint.BODY, 0,.94,0, .58,1,.33),
                new Part(Joint.LEFT_LEG, -.145,0,0, .24,.97,.29),
                new Part(Joint.RIGHT_LEG, .145,0,0, .24,.97,.29),
                new Part(Joint.LEFT_ARM, -.38,.77,0, .19,1.14,.23),
                new Part(Joint.RIGHT_ARM, .38,.77,0, .19,1.14,.23),
                new Part(Joint.HEAD, 0,1.93,0, .56,.57,.54)
            ));
            for (Eye eye : eyes) eye.appendTo(model);
            parts = model.toArray(Part[]::new);
        }
    }

    private final Part[] parts;
    private final int[] ids;
    private final UUID[] uuids;

    Forgotten(ServerLevel world) {
        this(world, Face.CLUSTER);
    }

    Forgotten(ServerLevel world, Face face) {
        parts = face.parts;
        ids = new int[parts.length];
        uuids = new UUID[parts.length];
        for (int i=0;i<parts.length;i++) {
            ids[i] = world.getNextEntityId();
            uuids[i] = UUID.randomUUID();
        }
    }

    int crackId() { return ids[0]; }
    ClientboundRemoveEntitiesPacket remove() { return new ClientboundRemoveEntitiesPacket(ids); }

    // Keep the eyes facing the pursued player even while walking around a corner.
    ClientboundBundlePacket frame(Vec3 feet, Vec3 forward, Vec3 target, double stride,
                                  boolean stopped, boolean initial) {
        var packets = new ArrayList<Packet<? super ClientGamePacketListener>>(initial ? 2*parts.length : parts.length);
        var delta = target.subtract(feet).multiply(1,0,1);
        var gaze = delta.lengthSqr()>.001 ? delta.normalize() : forward;
        // The original pursuit slid rigid limbs in opposing pairs without foot lift or body bob.
        double swing = stopped ? 0 : Math.sin(stride)*.15;
        for (int i=0;i<parts.length;i++) {
            var b = parts[i];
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
                        DataValue.create(BlockDisplayAccessor.getBlock(),b.block.defaultBlockState()),
                        DataValue.create(DisplayAccessor.getScale(),new Vector3f((float)b.width,(float)b.height,(float)b.depth)),
                        DataValue.create(DisplayAccessor.getBrightness(),eye ? new Brightness(15,15).pack() : 0),
                        DataValue.create(DisplayAccessor.getMovementTicks(),2))));
            } else packets.add(new ClientboundTeleportEntityPacket(ids[i],
                    new PositionMoveRotation(pos,Vec3.ZERO,yaw,0),Set.of(),false));
        }
        return new ClientboundBundlePacket(packets);
    }
}
