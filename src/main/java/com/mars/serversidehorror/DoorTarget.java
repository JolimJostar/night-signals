package com.mars.serversidehorror;

import com.mars.serversidehorror.mixin.InteractionAccessor;
import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.phys.Vec3;

/** Only the viewer receives these hitboxes. No world entity, collision or block swap. */
final class DoorTarget {
    // A vanilla interaction has a square footprint. Five slightly overlapping strips
    // cover the 3/16 thick door slab, just ahead of both faces and its edges.
    private static final int STRIPS=5;
    private final int[] ids;

    DoorTarget(ServerPlayer player,BlockPos first,BlockPos second) {
        ids=new int[second==null ? STRIPS : 2*STRIPS];
        var packets=new ArrayList<Packet<? super ClientGamePacketListener>>();
        cover(player,first,0,packets);
        if (second!=null) cover(player,second,STRIPS,packets);
        player.connection.send(new ClientboundBundlePacket(packets));
    }

    private void cover(ServerPlayer player,BlockPos pos,int offset,
                       ArrayList<Packet<? super ClientGamePacketListener>> packets) {
        var level=player.level();
        var shape=level.getBlockState(pos).getShape(level,pos).bounds().move(pos);
        var center=shape.getCenter();
        boolean alongX=shape.getXsize()>shape.getZsize();
        for (int i=0;i<STRIPS;i++) {
            double shift=(i+0.5)/STRIPS-0.5;
            var target=new Interaction(EntityTypes.INTERACTION,level);
            var data=(InteractionAccessor)target;
            data.nightSignalsWidth(0.21f);
            data.nightSignalsHeight(2.01f);
            data.nightSignalsResponse(true);
            int id=target.getId();
            ids[offset+i]=id;
            packets.add(new ClientboundAddEntityPacket(id,target.getUUID(),
                    center.x+(alongX ? shift : 0),pos.getY()-0.005,center.z+(alongX ? 0 : shift),
                    0,0,EntityTypes.INTERACTION,0,Vec3.ZERO,0));
            packets.add(new ClientboundSetEntityDataPacket(id,target.getEntityData().getNonDefaultValues()));
        }
    }

    int leaf(int id) {
        for (int i=0;i<ids.length;i++) if (ids[i]==id) return i/STRIPS;
        return -1;
    }

    void remove(ServerPlayer player) {
        player.connection.send(new ClientboundRemoveEntitiesPacket(ids));
    }
}
