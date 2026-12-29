package com.mars.serversidehorror;

import java.util.HashSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import static com.mars.serversidehorror.CommonClass.*;

public final class WatcherCheck {
    private static void check(boolean valid,String label) {
        if (!valid) throw new AssertionError(label);
    }

    private static ClientboundAddEntityPacket spawn(ServerPlayer player,List<Packet<?>> packets) {
        packets.clear();
        spawnFakePlayer(player,"MarsThePlanet_",40,true);
        check(PlayerEvents.of(player).watcherCount()==1,"automatic watcher placed");
        return packets.stream().filter(ClientboundAddEntityPacket.class::isInstance)
                .map(ClientboundAddEntityPacket.class::cast).findFirst().orElseThrow();
    }

    public static void run(ServerPlayer player,BlockPos at,List<Packet<?>> packets) {
        var saved=random;
        var level=player.level();
        var cover=at.east(5).above();
        var previous=level.getBlockState(cover);
        try {
            random=RandomSource.create(423);
            for (int trial=0;trial<64;trial++) {
                player.snapTo(at,trial*37,trial%3*50-50);
                var pos=Watcher.find(player,40,false).orElseThrow();
                var delta=Vec3.atBottomCenterOf(pos).subtract(player.position());
                var forward=Vec3.directionFromRotation(0,player.getYRot());
                check(forward.dot(delta)<0 && player.getLookAngle().dot(delta)<=0.01,
                        "outside yaw and camera for all headings");
                check(delta.length()>=10 && delta.length()<=40 && level.isLoaded(pos),"loaded, in range");
            }
            player.snapTo(at,0,0);
            var open=Watcher.atmosphere(level,at.east(4));
            level.setBlock(cover,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            check(Watcher.atmosphere(level,at.east(4))>open,"wall preference");
            level.setBlock(cover,Blocks.OAK_LOG.defaultBlockState(),Block.UPDATE_NONE);
            check(Watcher.atmosphere(level,at.east(4))>open,"tree preference");
            level.setBlock(cover,previous,Block.UPDATE_NONE);
            player.snapTo(at.above(12),0,0);
            check(Watcher.find(player,40,false).isEmpty(),"no unsupported or forward fallback");
            player.snapTo(at,0,0);
            System.out.println("NIGHTCHECK OK 64 watcher bearings, loaded terrain, cover and no unsupported fallback");

            var fake=spawn(player,packets);
            Vec3 start=player.position(), end=new Vec3(fake.getX(),fake.getY(),fake.getZ());
            Vec3 dir=end.subtract(start).normalize();
            Vec3 side=new Vec3(dir.z,0,-dir.x);
            // The owner can face the exact bearing through a wall without dismissing the watcher.
            BlockPos wall=BlockPos.containing(start.lerp(end,0.5)).above();
            var oldWall=level.getBlockState(wall);
            try {
                level.setBlock(wall,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
                float yaw=(float)Math.toDegrees(Math.atan2(-dir.x,dir.z));
                player.setYRot(yaw);
                packets.clear();
                for (int i=0;i<24;i++) PlayerEvents.tick();
                check(PlayerEvents.of(player).watcherCount()==1 && packets.isEmpty(),
                        "no recognition through opaque wall");
                player.setYRot(0);
            } finally {
                level.setBlock(wall,oldWall,Block.UPDATE_NONE);
            }
            Vec3 shift=start.add(side.scale(4)).add(0,1,0);
            packets.clear();
            player.snapTo(shift.x,shift.y,shift.z,0,0);
            for (int i=0;i<12;i++) PlayerEvents.tick();
            check(packets.stream().anyMatch(ClientboundRotateHeadPacket.class::isInstance),"head tracks lateral movement");
            check(packets.stream().anyMatch(ClientboundMoveEntityPacket.Rot.class::isInstance),"vertical tracking");
            check(packets.stream().noneMatch(ClientboundSoundPacket.class::isInstance),"silent watcher");
            packets.clear();
            for (int i=0;i<12;i++) PlayerEvents.tick();
            check(packets.isEmpty(),"no repeated rotations while still");
            var near=end.subtract(dir.scale(3.9));
            player.snapTo(near.x,near.y,near.z,0,0);
            for(int i=0;i<10;i++) PlayerEvents.tick();
            check(PlayerEvents.of(player).watcherCount()==1,"approach keeps exit delay");
            PlayerEvents.tick();
            check(PlayerEvents.of(player).watcherCount()==0
                    && packets.stream().anyMatch(ClientboundPlayerInfoRemovePacket.class::isInstance),
                    "proximity dismissal cleans private profile");
            System.out.println("NIGHTCHECK OK watcher tracking, stationary packet budget and close approach");

            player.snapTo(at,0,0);
            var durations=new HashSet<Integer>();
            for (int trial=0;trial<6;trial++) {
                spawn(player,packets);
                int elapsed=0;
                while (PlayerEvents.of(player).watcherCount()>0 && elapsed<=1200) {
                    PlayerEvents.tick();
                    elapsed++;
                }
                check(elapsed>=600 && elapsed<=1200,"unseen lifetime");
                durations.add(elapsed);
            }
            check(durations.size()>1,"random lifetime");
            System.out.println("NIGHTCHECK OK unseen watcher timeout 30-60 seconds");
        } finally {
            random=saved;
            level.setBlock(cover,previous,Block.UPDATE_NONE);
            PlayerEvents.stop(player);
            player.snapTo(at,0,0);
            packets.clear();
        }
    }
}
