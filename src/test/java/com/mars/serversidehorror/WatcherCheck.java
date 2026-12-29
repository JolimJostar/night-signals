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

    // Scattered trunks in the otherwise empty GameTest arena.
    public static void trunks(ServerPlayer player,BlockPos at,boolean present) {
        var state=(present ? Blocks.OAK_LOG : Blocks.AIR).defaultBlockState();
        for(int x:new int[]{-12,-9,-5,0,5,9,12}) {
            int z=(int)Math.round(Math.sqrt(144-x*x));
            for(int side:new int[]{-1,1}) for(int y=0;y<3;y++)
                player.level().setBlock(at.offset(x,y,z*side),state,Block.UPDATE_NONE);
        }
    }

    private static void placement(ServerPlayer player,BlockPos at,List<Packet<?>> packets) {
        var level=player.level();
        player.snapTo(at,0,0);
        packets.clear();
        spawnFakePlayer(player,"Observer",40,true);
        spawnFakePlayer(player,"Observer",14,true,true);
        check(packets.isEmpty() && PlayerEvents.of(player).watcherCount()==0,"skip exposed spawns");
        var path=new WatcherPath(player);
        var start=at.south(8);
        var obstacle=start.south();
        try {
            for(int i=0;i<3;i++) level.setBlock(obstacle.above(i),Blocks.GLASS.defaultBlockState(),Block.UPDATE_NONE);
            check(!Double.isFinite(path.coverCost(start)) && Watcher.find(player,14,true).isEmpty(),"glass cannot hide a watcher");
            for(int i=0;i<3;i++) level.setBlock(obstacle.above(i),Blocks.OAK_LOG.defaultBlockState(),Block.UPDATE_NONE);
            check(path.coverCost(start)<=5,"short route around a trunk");
            check(!Double.isFinite(path.coverCost(start.north(4))),"distant hiding place is insufficient");
            for(int x=-7;x<=7;x++) for(int y=0;y<3;y++)
                level.setBlock(obstacle.offset(x,y,0),Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            check(!Double.isFinite(path.coverCost(start)),"wall without a reachable corner");
        } finally {
            for(int x=-7;x<=7;x++) for(int y=0;y<3;y++)
                level.setBlock(obstacle.offset(x,y,0),Blocks.AIR.defaultBlockState(),Block.UPDATE_NONE);
        }
        System.out.println("NIGHTCHECK OK watcher spawn rejects open fields, glass, distant and unreachable cover");
    }

    public static void run(ServerPlayer player,BlockPos at,List<Packet<?>> packets) {
        var saved=random;
        var level=player.level();
        var cover=at.east(5).above();
        var previous=level.getBlockState(cover);
        try {
            random=RandomSource.create(423);
            placement(player,at,packets);
            trunks(player,at,true);
            var path=new WatcherPath(player);
            for (int trial=0;trial<64;trial++) {
                player.snapTo(at,trial*37,trial%3*50-50);
                var pos=Watcher.find(player,40,false).orElseThrow();
                check(path.coverCost(pos)<=5,"reachable nearby cover for every spawn");
                var route=new java.util.ArrayDeque<BlockPos>();
                check(path.plan(pos,route) && route.size()<=5 &&
                        path.concealed(Vec3.atBottomCenterOf(route.getLast())),"escape ends behind cover");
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
            trunks(player,at,false);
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
            check(PlayerEvents.of(player).watcherCount()==1,"proximity triggers flight");
            player.setYRot((float)Math.toDegrees(Math.atan2(dir.x,-dir.z)));
            for(int i=0;i<40;i++) PlayerEvents.tick();
            check(PlayerEvents.of(player).watcherCount()==0
                    && packets.stream().anyMatch(ClientboundPlayerInfoRemovePacket.class::isInstance),
                    "proximity dismissal cleans private profile");
            System.out.println("NIGHTCHECK OK watcher tracking, stationary packet budget and close approach");

            player.snapTo(at,0,0);
            trunks(player,at,true);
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
            trunks(player,at,false);
            escape(player,at,packets);
            pits(player,at,packets);
        } finally {
            trunks(player,at,false);
            random=saved;
            level.setBlock(cover,previous,Block.UPDATE_NONE);
            PlayerEvents.stop(player);
            player.snapTo(at,0,0);
            packets.clear();
        }
    }

    private static void pits(ServerPlayer owner,BlockPos at,List<Packet<?>> packets) {
        var level=owner.level();
        var path=new WatcherPath(owner);
        var lip=at.south(12);
        var start=lip.north(2);
        var origin=Vec3.atBottomCenterOf(start);
        var ghost=new ServerPlayer(level.getServer(),level,
                new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"Observer"),
                net.minecraft.server.level.ClientInformation.createDefault());
        var old=new java.util.HashMap<BlockPos,net.minecraft.world.level.block.state.BlockState>();
        try {
            owner.snapTo(at,0,0);
            for(int i=1;i<=WatcherPath.MAX_DROP+2;i++) {
                var block=lip.below(i);
                old.put(block,level.getBlockState(block));
                level.setBlock(block,Blocks.AIR.defaultBlockState(),Block.UPDATE_NONE);
            }
            level.setBlock(lip.below(WatcherPath.MAX_DROP+2),Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            check(path.landing(lip)==null && !Double.isFinite(path.coverCost(start)),"reject excessive drop");
            for(int depth:new int[]{WatcherPath.MAX_DROP,6,2}) {
                var bottom=lip.below(depth);
                level.setBlock(bottom.below(),Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
                check(bottom.equals(path.landing(lip)) && path.coverCost(start)<=5,"pit within escape budget "+depth);
                if(depth==6) {
                    owner.snapTo(at,180,0);
                    for(boolean preview:new boolean[]{true,false}) {
                        var spot=java.util.Optional.<BlockPos>empty();
                        for(int n=0;n<24 && spot.isEmpty();n++) spot=Watcher.find(owner,preview?14:40,preview);
                        check(spot.isPresent() && path.coverCost(spot.get())<=5,"spawn with only a pit for cover");
                    }
                    owner.snapTo(at,0,0);
                }
                ghost.absSnapTo(origin.x,origin.y,origin.z);
                var run=new WatcherEscape(owner,ghost);
                var codec=new VecDeltaCodec();
                codec.setBase(origin);
                int falling=0;
                double speed=0;
                for(int tick=0;tick<50 && ghost.getY()>bottom.getY();tick++) {
                    packets.clear();
                    check(!run.tick(),"cannot vanish mid-fall");
                    var move=packets.stream().filter(ClientboundMoveEntityPacket.PosRot.class::isInstance)
                            .map(ClientboundMoveEntityPacket.PosRot.class::cast).findFirst().orElseThrow();
                    var pos=move.getPositionDelta().decode(codec).endPosition();
                    check(pos.distanceTo(ghost.position())<0.001,"client follows falling watcher");
                    check(level.noCollision(ghost,ghost.getBoundingBox()),"pit edge collision");
                    double dy=codec.getBase().y-pos.y;
                    if(dy>0) {
                        check(ghost.blockPosition().getZ()==lip.getZ() && dy<2,"clears the rim and falls smoothly");
                        check(move.isOnGround()==(ghost.getY()==bottom.getY()),"landing reported on correct tick");
                        if(!move.isOnGround()) check(dy>speed,"accelerates under gravity");
                        speed=dy;
                        falling++;
                    }
                    codec.setBase(pos);
                }
                check(ghost.position().equals(Vec3.atBottomCenterOf(bottom)) && falling>=6,"land on pit floor");
                for(int t=0;t<4;t++) check(!run.tick(),"wait behind pit rim");
                if(depth==6) {
                    owner.snapTo(lip.above(2),0,90);
                    for(int t=0;t<8;t++) check(!run.tick(),"viewer looking down shaft keeps watcher visible");
                    owner.snapTo(at,0,0);
                    for(int t=0;t<4;t++) check(!run.tick(),"restart concealment after re-exposure");
                }
                check(run.tick(),"disappear once hidden below rim");
                System.out.println("NIGHTCHECK OK watcher pit depth "+depth+" landed after "+falling+" falling ticks");
            }
            // Place the fire directly on the floor so it survives the block update.
            level.setBlock(lip.below(2),Blocks.FIRE.defaultBlockState(),Block.UPDATE_NONE);
            check(level.getBlockState(lip.below(2)).is(Blocks.FIRE) && path.landing(lip)==null,"burning pit floor");
            level.setBlock(lip.below(2),Blocks.AIR.defaultBlockState(),Block.UPDATE_NONE);
            for(var hazard:List.of(Blocks.WATER,Blocks.LAVA,Blocks.POWDER_SNOW)) {
                level.setBlock(lip.below(),hazard.defaultBlockState(),Block.UPDATE_NONE);
                check(path.landing(lip)==null,"blocked shaft "+hazard);
            }
            level.setBlock(lip.below(),Blocks.AIR.defaultBlockState(),Block.UPDATE_NONE);
            level.setBlock(lip.below(3),Blocks.MAGMA_BLOCK.defaultBlockState(),Block.UPDATE_NONE);
            check(path.landing(lip)==null,"no landing on magma");
            level.setBlock(lip.below(3),Blocks.AIR.defaultBlockState(),Block.UPDATE_NONE);
            ghost.absSnapTo(origin.x,origin.y,origin.z);
            var changed=new WatcherEscape(owner,ghost);
            for(int i=0;i<10;i++) check(!changed.tick(),"begin descent");
            check(ghost.getY()<lip.getY() && ghost.getY()>lip.getY()-2,"midair before obstruction");
            level.setBlock(lip.below(4),Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            for(int i=0;i<15 && ghost.getY()>lip.getY()-3;i++) check(!changed.tick(),"adjust landing");
            check(ghost.position().equals(Vec3.atBottomCenterOf(lip.below(3))),"land on newly placed floor");
            System.out.println("NIGHTCHECK OK pit-only spawns, visible shaft, excessive depth, changed and unsafe landings");
        } finally {
            old.forEach((pos,state)->level.setBlock(pos,state,Block.UPDATE_NONE));
            owner.snapTo(at,0,0);
            packets.clear();
        }
    }

    private static void escape(ServerPlayer owner,BlockPos at,List<Packet<?>> packets) {
        var level=owner.level();
        var start=at.south(8);
        var wall=at.south(9).east(2);
        var ghost=new ServerPlayer(level.getServer(),level,
                new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"Observer"),
                net.minecraft.server.level.ClientInformation.createDefault());
        owner.snapTo(at,0,0);
        var origin=Vec3.atBottomCenterOf(start);
        ghost.absSnapTo(origin.x,origin.y,origin.z);
        var codec=new VecDeltaCodec();
        codec.setBase(origin);
        var old=new java.util.HashMap<BlockPos,net.minecraft.world.level.block.state.BlockState>();
        try {
            var low=at.south(4);
            old.put(low,level.getBlockState(low));
            old.put(low.above(),level.getBlockState(low.above()));
            for(var block:List.of(Blocks.STONE,Blocks.GLASS)) {
                level.setBlock(low,block.defaultBlockState(),Block.UPDATE_NONE);
                var top=block==Blocks.GLASS ? Blocks.GLASS : Blocks.AIR;
                level.setBlock(low.above(),top.defaultBlockState(),Block.UPDATE_NONE);
                if (block==Blocks.GLASS) {
                    var waiting=new Watcher();
                    int ticks=0;
                    while (ghost.position().equals(origin) && ticks++<1210)
                        check(!waiting.expired(owner,ghost),"timeout cannot remove a watcher behind glass");
                    check(ticks>=610 && ticks<=1210,"watcher flees on timeout through glass");
                    ghost.absSnapTo(origin.x,origin.y,origin.z);
                }
                var run=new WatcherEscape(owner,ghost);
                check(!run.tick() && ghost.position().distanceTo(origin)>0.1,"still visible past "+block);
                ghost.absSnapTo(origin.x,origin.y,origin.z);
            }
            level.setBlock(low,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            level.setBlock(low.above(),Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            var hiding=new WatcherEscape(owner,ghost);
            for(int i=0;i<4;i++) check(!hiding.tick() && ghost.position().equals(origin),"hold behind cover");
            level.setBlock(low.above(),old.get(low.above()),Block.UPDATE_NONE);
            check(!hiding.tick() && ghost.position().distanceTo(origin)>0.1,"resume flight if exposed again");
            level.setBlock(low,old.get(low),Block.UPDATE_NONE);
            ghost.absSnapTo(origin.x,origin.y,origin.z);
            ghost.setSprinting(false);
            System.out.println("NIGHTCHECK OK low walls, glass and interrupted watcher cover");

            for (int dx=0;dx<3;dx++) for(int dy=0;dy<3;dy++) {
                var block=wall.offset(dx,dy,0);
                old.put(block,level.getBlockState(block));
                level.setBlock(block,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            }
            PlayerEvents.of(owner).watch(ghost,true);
            packets.clear();
            int moves=0, lastSeen=0;
            for (int t=1;t<=100;t++) {
                PlayerEvents.tick();
                for (var packet:packets) {
                    if (packet instanceof ClientboundMoveEntityPacket.PosRot pos) {
                        var actual=pos.getPositionDelta().decode(codec).endPosition();
                        check(actual.distanceTo(codec.getBase())<=0.282,"bounded sprint speed");
                        check(actual.distanceTo(ghost.position())<0.001,"client follows server coordinates");
                        check(level.noCollision(ghost,ghost.getBoundingBox()),"no wall clipping");
                        codec.setBase(actual);
                        moves++;
                    }
                }
                packets.clear();
                if (owner.hasLineOfSight(ghost)) lastSeen=t;
                if (PlayerEvents.of(owner).watcherCount()==0) {
                    check(moves>=8 && lastSeen>=16 && t-lastSeen>=5,"wait for cover and interpolation");
                    check(ghost.getZ()>wall.getZ()+1,"behind wall");
                    System.out.println("NIGHTCHECK OK watcher ran behind cover in "+moves+" moves before removal");
                    return;
                }
            }
            throw new AssertionError("did not find wall cover: "+ghost.position());
        } finally {
            PlayerEvents.stop(owner);
            old.forEach((pos,state)->level.setBlock(pos,state,Block.UPDATE_NONE));
        }
    }
}
