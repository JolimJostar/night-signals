package com.mars.serversidehorror;

import java.util.HashSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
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

    // Keep the tops above the six-block search range so the yaw-only
    // boundary test always observes a watcher at the player's eye level.
    public static void trunks(ServerPlayer player,BlockPos at,boolean present) {
        var state=(present ? Blocks.OAK_LOG : Blocks.AIR).defaultBlockState();
        for(int x:new int[]{-12,-9,-5,0,5,9,12}) {
            int z=(int)Math.round(Math.sqrt(144-x*x));
            for(int side:new int[]{-1,1}) for(int y=0;y<8;y++)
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
            check(!Double.isFinite(path.cover(start).cost()) && Watcher.find(player,14,true).isEmpty(),"glass cannot hide a watcher");
            for(int i=0;i<3;i++) level.setBlock(obstacle.above(i),Blocks.OAK_LOG.defaultBlockState(),Block.UPDATE_NONE);
            check(path.cover(start).cost()<=5,"short route around a trunk");
            check(!Double.isFinite(path.cover(start.north(4)).cost()),"distant hiding place is insufficient");
            for(int x=-7;x<=7;x++) for(int y=0;y<3;y++)
                level.setBlock(obstacle.offset(x,y,0),Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            check(!Double.isFinite(path.cover(start).cost()),"wall without a reachable corner");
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
            narrowCover(player,at,packets);
            pursuit(player,at,packets);
            trunks(player,at,true);
            var path=new WatcherPath(player);
            for (int trial=0;trial<64;trial++) {
                player.snapTo(at,trial*37,trial%3*50-50);
                var pos=Watcher.find(player,40,false).orElseThrow();
                check(path.cover(pos).cost()<=5,"reachable nearby cover for every spawn");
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
            player.snapTo(at.above(16),0,0);
            check(Watcher.find(player,40,false).isEmpty(),"no unsupported or forward fallback");
            player.snapTo(at,0,0);
            System.out.println("NIGHTCHECK OK 64 watcher bearings, loaded terrain, cover and no unsupported fallback");

            var fake=spawn(player,packets);
            trunks(player,at,false);
            Vec3 start=player.position(), end=new Vec3(fake.getX(),fake.getY(),fake.getZ());
            Vec3 dir=end.subtract(start).normalize();
            Vec3 side=new Vec3(dir.z,0,-dir.x);
            // The owner can face the exact bearing through a wall without dismissing the watcher.
            // An exact midpoint can be a grid corner. Put the blocker
            // inside the ray, not in a cell the ray only grazes.
            BlockPos wall=BlockPos.containing(start.lerp(end,0.49)).above();
            var oldWall=level.getBlockState(wall);
            try {
                level.setBlock(wall,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
                var obstruction=level.clip(new net.minecraft.world.level.ClipContext(player.getEyePosition(),
                        end.add(0,1.62,0),net.minecraft.world.level.ClipContext.Block.COLLIDER,
                        net.minecraft.world.level.ClipContext.Fluid.NONE,player));
                check(obstruction.getBlockPos().equals(wall),"test wall intersects gaze");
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
            doors(player,at,packets);
        } finally {
            trunks(player,at,false);
            random=saved;
            level.setBlock(cover,previous,Block.UPDATE_NONE);
            PlayerEvents.stop(player);
            player.snapTo(at,0,0);
            packets.clear();
        }
    }

    private static void pursuit(ServerPlayer owner,BlockPos at,List<Packet<?>> packets) {
        var level=owner.level();
        var ghost=new ServerPlayer(level.getServer(),level,
                new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"Observer"),
                net.minecraft.server.level.ClientInformation.createDefault());
        var origin=Vec3.atBottomCenterOf(at);
        boolean wasSprinting=owner.isSprinting();
        try {
            owner.setSprinting(true);
            for(boolean diagonal:new boolean[]{false,true}) {
                var start=Vec3.atBottomCenterOf(diagonal ? at.south(5).east(5) : at.south(7));
                var chase=start.subtract(origin).normalize();
                var watcher=new Watcher();
                ghost.absSnapTo(start.x,start.y,start.z);
                var codec=new VecDeltaCodec();
                codec.setBase(start);
                int moves=0;
                double covered=0,firstGap=0;
                for(int tick=0;tick<48;tick++) {
                    var pos=origin.add(chase.scale(tick*5.612/20));
                    owner.snapTo(pos.x,pos.y,pos.z,diagonal ? -45 : 0,0);
                    packets.clear();
                    check(!watcher.expired(owner,ghost),"watcher stays visible during pursuit");
                    var steps=packets.stream().filter(ClientboundMoveEntityPacket.PosRot.class::isInstance)
                            .map(ClientboundMoveEntityPacket.PosRot.class::cast).toList();
                    double gap=ghost.position().distanceTo(pos);
                    check(gap>5.6,"sprinting viewer never reaches watcher, gap "+gap);
                    if(steps.isEmpty()) {
                        check(moves==0 && gap>6,"no pauses or delayed flight during a rush");
                        continue;
                    }
                    check(steps.size()==1,"one movement per chase tick");
                    var next=steps.getFirst().getPositionDelta().decode(codec).endPosition();
                    check(next.distanceTo(ghost.position())<0.001,"chase packet matches position");
                    double stride=next.distanceTo(codec.getBase());
                    check(stride<=0.401,"bounded chase speed");
                    covered+=stride;
                    codec.setBase(next);
                    if(++moves==1) firstGap=gap;
                    if(moves==20) check(covered>=7.95 && covered<=8.01,"first second of pursuit "+covered);
                    if(moves==40) {
                        check(covered>=15.5 && gap>firstGap+3.7,"gain distance through replanning "+covered+" gap "+gap);
                        break;
                    }
                }
                check(moves==40,"two seconds of continuous escape");
            }
            owner.snapTo(at,0,0);
            var waiting=new Watcher();
            ghost.absSnapTo(origin.x,origin.y,origin.z+5);
            for(int i=0;i<8;i++) {
                owner.snapTo(origin.x,origin.y,origin.z-i*0.28,0,0);
                check(!waiting.expired(owner,ghost) && ghost.getZ()==origin.z+5,"running away does not trigger pursuit");
            }
            System.out.println("NIGHTCHECK OK watcher outruns sprint on straight and diagonal routes through replanning");
        } finally {
            owner.setSprinting(wasSprinting);
            owner.snapTo(at,0,0);
            packets.clear();
        }
    }

    private static void narrowCover(ServerPlayer owner,BlockPos at,List<Packet<?>> packets) {
        var level=owner.level();
        var path=new WatcherPath(owner);
        var old=new java.util.HashMap<BlockPos,net.minecraft.world.level.block.state.BlockState>();
        var ghost=new ServerPlayer(level.getServer(),level,
                new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"Observer"),
                net.minecraft.server.level.ClientInformation.createDefault());
        try {
            var pillar=at.south(12);
            var start=pillar.north();
            var pit=start.east();
            owner.snapTo(at,0,0);
            for(int y=1;y<=4;y++) {
                var pos=pit.below(y);
                old.put(pos,level.getBlockState(pos));
                level.setBlock(pos,Blocks.AIR.defaultBlockState(),Block.UPDATE_NONE);
            }
            check(path.cover(start).drop(),"one step into the pit when it is the only cover");
            for(var pos:List.of(pillar,pillar.above())) {
                old.put(pos,level.getBlockState(pos));
                level.setBlock(pos,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            }
            var cover=path.cover(start);
            check(!cover.drop() && cover.cost()<=5,"prefer two stacked blocks over adjacent pit");
            var origin=Vec3.atBottomCenterOf(start);
            ghost.absSnapTo(origin.x,origin.y,origin.z);
            var run=new WatcherEscape(owner,ghost);
            int hidden=0;
            boolean gone=false;
            for(int i=0;i<32 && !gone;i++) {
                hidden=path.concealed(ghost.position()) ? hidden+1 : 0;
                gone=run.tick();
                check(ghost.getY()==origin.y && level.noCollision(ghost,ghost.getBoundingBox()),"stay on foot around pillar");
            }
            check(gone && hidden==3,"disappear after brief pillar cover");
            for(boolean preview:new boolean[]{true,false}) {
                owner.snapTo(at,preview ? 0 : 180,0);
                for(int trial=0;trial<12;trial++) {
                    var spot=Watcher.find(owner,preview?14:40,preview).orElseThrow();
                    var escape=path.cover(spot);
                    check(!escape.drop() && escape.cost()<=5 && spot.getY()==at.getY(),"spawn by pillar instead of pit");
                }
            }
            old.forEach((pos,state)->level.setBlock(pos,state,Block.UPDATE_NONE));
            // The only cover is one column, viewed from different angles.
            for(int x=0;x<=12;x++) {
                int z=(int)Math.round(Math.sqrt(144-x*x));
                var wall=at.offset(x,0,z);
                for(var pos:List.of(wall,wall.above())) {
                    old.put(pos,level.getBlockState(pos));
                    level.setBlock(pos,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
                }
                float yaw=(float)Math.toDegrees(Math.atan2(-x,z));
                for(boolean preview:new boolean[]{true,false}) {
                    owner.snapTo(at,preview ? yaw : yaw+180,0);
                    var spot=Watcher.find(owner,preview?14:40,preview);
                    check(spot.isPresent() && spot.get().getY()==at.getY(),"single pillar at "+x+","+z+" preview="+preview);
                }
                old.forEach((pos,state)->level.setBlock(pos,state,Block.UPDATE_NONE));
            }
            System.out.println("NIGHTCHECK OK two-block pillar at 13 angles, brief concealment and priority over pit");
        } finally {
            old.forEach((pos,state)->level.setBlock(pos,state,Block.UPDATE_NONE));
            packets.clear();
            owner.snapTo(at,0,0);
        }
    }

    private static void doors(ServerPlayer owner,BlockPos at,List<Packet<?>> packets) {
        var level=owner.level();
        owner.snapTo(at,0,0);
        var path=new WatcherPath(owner);
        var start=at.south(8);
        var door=start.south(2);
        var origin=Vec3.atBottomCenterOf(start);
        var ghost=new ServerPlayer(level.getServer(),level,
                new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"Observer"),
                net.minecraft.server.level.ClientInformation.createDefault());
        var old=new java.util.HashMap<BlockPos,net.minecraft.world.level.block.state.BlockState>();
        try {
            // No reachable corner on this side. The watcher must go through.
            for(int x=-9;x<=9;x++) for(int y=0;y<3;y++) {
                var p=door.offset(x,y,0);
                old.put(p,level.getBlockState(p));
                level.setBlock(p,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            }
            var oak=Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING,Direction.SOUTH);
            var iron=Blocks.IRON_DOOR.defaultBlockState().setValue(DoorBlock.FACING,Direction.NORTH);
            for(var state:List.of(iron,oak.setValue(DoorBlock.FACING,Direction.EAST),oak,
                    Blocks.SPRUCE_DOOR.defaultBlockState().setValue(DoorBlock.FACING,Direction.NORTH),
                    Blocks.COPPER_DOOR.asList().getFirst().defaultBlockState().setValue(DoorBlock.FACING,Direction.SOUTH),
                    iron.setValue(DoorBlock.OPEN,true),oak.setValue(DoorBlock.OPEN,true))) {
                var top=state.setValue(DoorBlock.HALF,DoubleBlockHalf.UPPER);
                level.setBlock(door,state,Block.UPDATE_NONE);
                level.setBlock(door.above(),top,Block.UPDATE_NONE);
                if (state==iron || state.getValue(DoorBlock.FACING)==Direction.EAST) {
                    check(!Double.isFinite(path.cover(start).cost()),"closed iron and sideways panel block travel");
                    continue;
                }
                check(path.cover(start).cost()<=5,"usable door route "+state);
                ghost.absSnapTo(origin.x,origin.y,origin.z);
                ghost.setSprinting(false);
                PlayerEvents.of(owner).watch(ghost,true);
                packets.clear();
                for(int i=0;i<70 && PlayerEvents.of(owner).watcherCount()>0;i++) {
                    PlayerEvents.tick();
                    check(level.getBlockState(door)==state && level.getBlockState(door.above())==top,
                            "watcher never changes the world door");
                }
                check(ghost.getZ()>door.getZ()+1 && PlayerEvents.of(owner).watcherCount()==0,
                        "through doorway and out of sight "+state+" at "+ghost.position());
                var blocks=packets.stream().filter(ClientboundBlockUpdatePacket.class::isInstance)
                        .map(ClientboundBlockUpdatePacket.class::cast).toList();
                var sounds=packets.stream().filter(ClientboundSoundPacket.class::isInstance)
                        .map(ClientboundSoundPacket.class::cast).toList();
                if (state.getValue(DoorBlock.OPEN)) {
                    check(blocks.isEmpty() && sounds.isEmpty(),"leave already open doors alone");
                } else {
                    var type=((DoorBlock)state.getBlock()).type();
                    check(blocks.size()==4 && sounds.size()==2 && sounds.getFirst().getSound().value()==type.doorOpen()
                            && sounds.getLast().getSound().value()==type.doorClose(),"one door sound per action");
                    for(int i=0;i<4;i++) {
                        var half=i%2==0 ? state : top;
                        check(blocks.get(i).getPos().equals(door.above(i%2))
                                && blocks.get(i).getBlockState()==half.setValue(DoorBlock.OPEN,i<2),
                                "open and restore both halves");
                    }
                }
            }
            for(boolean changed:new boolean[]{false,true}) {
                level.setBlock(door,oak,Block.UPDATE_NONE);
                level.setBlock(door.above(),oak.setValue(DoorBlock.HALF,DoubleBlockHalf.UPPER),Block.UPDATE_NONE);
                ghost.absSnapTo(origin.x,origin.y,origin.z);
                PlayerEvents.of(owner).watch(ghost,true);
                packets.clear();
                for(int i=0;i<35 && packets.stream().noneMatch(ClientboundBlockUpdatePacket.class::isInstance);i++)
                    PlayerEvents.tick();
                check(packets.stream().anyMatch(ClientboundBlockUpdatePacket.class::isInstance),"door opened before stop");
                if(changed) {
                    level.setBlock(door,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
                    level.setBlock(door.above(),Blocks.AIR.defaultBlockState(),Block.UPDATE_NONE);
                }
                packets.clear();
                PlayerEvents.stop(owner);
                var updates=packets.stream().filter(ClientboundBlockUpdatePacket.class::isInstance)
                        .map(ClientboundBlockUpdatePacket.class::cast).toList();
                check(updates.size()==2 && updates.stream().allMatch(u->u.getBlockState()==level.getBlockState(u.getPos())),
                        "stop restores live states including replacement blocks");
            }
            System.out.println("NIGHTCHECK OK watcher door crossings, private updates, iron, existing open doors and stop");
        } finally {
            PlayerEvents.stop(owner);
            old.forEach((pos,state)->level.setBlock(pos,state,Block.UPDATE_NONE));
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
            // No floor in the column. The rim alone must be enough.
            for(int y=lip.getY()-1;y>=level.getMinY();y--) {
                var block=lip.atY(y);
                old.put(block,level.getBlockState(block));
                level.setBlock(block,Blocks.AIR.defaultBlockState(),Block.UPDATE_NONE);
            }
            check(path.cover(start).cost()==2,"no cost for depth or need for a landing");
            for(var material:List.of(Blocks.WATER,Blocks.LAVA,Blocks.POWDER_SNOW,Blocks.AIR)) {
                level.setBlock(lip.below(),material.defaultBlockState(),Block.UPDATE_NONE);
                check(path.cover(start).cost()==2,"ignore material at rim "+material);
                if(material==Blocks.LAVA) {
                    owner.snapTo(at,180,0);
                    for(boolean preview:new boolean[]{true,false}) {
                        var spot=java.util.Optional.<BlockPos>empty();
                        for(int n=0;n<24 && spot.isEmpty();n++) spot=Watcher.find(owner,preview?14:40,preview);
                        check(spot.isPresent() && path.cover(spot.get()).cost()<=5,"spawn with only lava pit for cover");
                    }
                    owner.snapTo(at,0,0);
                }
                ghost.absSnapTo(origin.x,origin.y,origin.z);
                var run=new WatcherEscape(owner,ghost);
                var codec=new VecDeltaCodec();
                codec.setBase(origin);
                int hidden=0;
                double speed=0;
                boolean removed=false;
                for(int tick=0;tick<35;tick++) {
                    packets.clear();
                    hidden=path.concealed(ghost.position()) ? hidden+1 : 0;
                    if(run.tick()) {
                        check(hidden==5 && speed>0 && ghost.getY()>lip.getY()-10,"vanish in free fall after cover");
                        removed=true;
                        break;
                    }
                    var move=packets.stream().filter(ClientboundMoveEntityPacket.PosRot.class::isInstance)
                            .map(ClientboundMoveEntityPacket.PosRot.class::cast).findFirst().orElseThrow();
                    var pos=move.getPositionDelta().decode(codec).endPosition();
                    check(pos.distanceTo(ghost.position())<0.001,"client follows falling watcher");
                    check(level.noCollision(ghost,ghost.getBoundingBox()),"pit edge collision");
                    double dy=codec.getBase().y-pos.y;
                    if(dy>0 || speed>0) {
                        check(ghost.blockPosition().getZ()==lip.getZ() && !move.isOnGround(),"clears rim");
                        check(dy>speed,"continues accelerating while hidden");
                        speed=dy;
                    }
                    codec.setBase(pos);
                }
                check(removed,"escape through "+material);
            }
            System.out.println("NIGHTCHECK OK watcher vanishes mid-fall in bottomless, lava, water and powder snow pits");

            ghost.absSnapTo(origin.x,origin.y,origin.z);
            var watched=new WatcherEscape(owner,ghost);
            for(int i=0;i<18 && !path.concealed(ghost.position());i++) check(!watched.tick(),"begin descent");
            check(path.concealed(ghost.position()),"rim blocks viewer");
            for(int i=0;i<3;i++) check(!watched.tick(),"interpolation delay");
            owner.snapTo(lip.above(2),0,90);
            for(int i=0;i<30 && ghost.getY()>lip.getY()-24;i++)
                check(!watched.tick(),"no disappearance while looking down shaft");
            check(ghost.getY()<lip.getY()-20,"falls beyond old depth cap");
            level.setBlock(lip.below(30),Blocks.MAGMA_BLOCK.defaultBlockState(),Block.UPDATE_NONE);
            for(int i=0;i<8;i++) check(!watched.tick(),"visible after floor added");
            check(ghost.getY()==lip.getY()-29,"solid magma still stops motion");
            owner.snapTo(at,0,0);
            for(int i=0;i<2;i++) check(!watched.tick(),"re-exposure resets timer");
            check(watched.tick(),"vanish once hidden again");

            level.setBlock(lip.below(3),Blocks.MAGMA_BLOCK.defaultBlockState(),Block.UPDATE_NONE);
            level.setBlock(lip.below(2),Blocks.FIRE.defaultBlockState(),Block.UPDATE_NONE);
            check(level.getBlockState(lip.below(2)).is(Blocks.FIRE) && path.cover(start).cost()==2,"ignore fire on magma");
            System.out.println("NIGHTCHECK OK watcher visible beyond 20 blocks, solid collision and re-exposure");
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
            for(int i=0;i<2;i++) check(!hiding.tick() && ghost.position().equals(origin),"hold behind cover");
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
                        check(actual.distanceTo(codec.getBase())<=0.401,"bounded sprint speed");
                        check(actual.distanceTo(ghost.position())<0.001,"client follows server coordinates");
                        check(level.noCollision(ghost,ghost.getBoundingBox()),"no wall clipping");
                        codec.setBase(actual);
                        moves++;
                    }
                }
                packets.clear();
                if (owner.hasLineOfSight(ghost)) lastSeen=t;
                if (PlayerEvents.of(owner).watcherCount()==0) {
                    check(moves>=8 && lastSeen>=16 && t-lastSeen>=3,"wait for cover and interpolation");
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
