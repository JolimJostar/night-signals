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
    private static WatcherOptions options() { return EventId.WATCHER.options(WatcherOptions.class); }

    private static Watcher.Site find(ServerPlayer player, int radius) {
        return find(player, radius, null);
    }

    private static Watcher.Site find(ServerPlayer player, int radius, WatcherReveal.Kind mode) {
        return Watcher.find(player, radius, mode, WatcherSession.KEY.of(player).search(EventId.WATCHER, false), options());
    }

    private static void check(boolean valid,String label) {
        if (!valid) throw new AssertionError(label);
    }

    // Use a repeatable step-out for the gaze and lifetime tests. The
    // separate reveal tests exercise the entrance styles and interruptions.
    public static Vec3 standing(ServerPlayer player,List<Packet<?>> packets,int radius) {
        var saved=PlayerEvents.of(player).random;
        packets.clear();
        try {
            long seed=saved.nextLong();
            while (RandomSource.create(seed).nextInt(10)>=5) seed++;
            PlayerEvents.of(player).random=RandomSource.create(seed);
            check(TestEvents.spawnFakePlayer(player,null,radius,true),"watcher placed");
        } finally { if (PlayerEvents.find(player) != null) PlayerEvents.find(player).random = saved; }
        var spawn=packets.stream().filter(ClientboundAddEntityPacket.class::isInstance)
                .map(ClientboundAddEntityPacket.class::cast).findFirst().orElseThrow();
        var start=new Vec3(spawn.getX(),spawn.getY(),spawn.getZ());
        check(new WatcherPath(player,options()).concealed(start) && start.distanceTo(player.position())>=20,"immediate hidden spawn");
        var codec=new VecDeltaCodec();
        codec.setBase(start);
        for(int tick=1;tick<=48;tick++) {
            packets.clear();
            PlayerEvents.tick();
            boolean moved=false;
            for (var packet:packets) {
                if (packet instanceof ClientboundMoveEntityPacket.PosRot move) {
                    var pos=move.getPositionDelta().decode(codec).endPosition();
                    check(pos.distanceTo(codec.getBase())<=0.126,"walk speed on arrival");
                    check(pos.distanceTo(player.position())>=19.999,"walk stays outside spawn minimum");
                    codec.setBase(pos);
                    moved=true;
                }
            }
            if (!moved) {
                check(tick>1,"walk on first tick");
                packets.clear();
                check(TestEvents.watchers(player)==1,"standing watcher");
                return codec.getBase();
            }
        }
        throw new AssertionError("no step out");
    }

    // Keep the tops above the fifteen-block search range so the yaw-only
    // boundary test always observes a watcher at the player's eye level.
    public static void trunks(ServerPlayer player,BlockPos at,boolean present) {
        var state=(present ? Blocks.OAK_LOG : Blocks.AIR).defaultBlockState();
        for(int x:new int[]{-24,-20,-8,0,8,20,24}) {
            int z=(int)Math.round(Math.sqrt(576-x*x));
            for(int side:new int[]{-1,1}) for(int y=0;y<17;y++)
                player.level().setBlock(at.offset(x,y,z*side),state,Block.UPDATE_NONE);
        }
    }

    private static void directedPlacement(ServerPlayer owner, BlockPos at) {
        var target = Vec3.atBottomCenterOf(at.north(24));
        var path = new WatcherPath(owner, options(), false);
        var search = new Watcher.Search();
        owner.snapTo(at, 0, 65);
        for (var mode : WatcherPlacement.Mode.values()) {
            if (mode == WatcherPlacement.Mode.FOCUS) continue;
            var placement = new WatcherPlacement(mode, mode == WatcherPlacement.Mode.TARGETED ? target : null, 80);
            var plan = Watcher.find(owner, 40, WatcherReveal.Kind.STEP, search.directed(placement), options()).plan();
            check(plan != null, "directed placement " + mode);
            var feet = Vec3.atBottomCenterOf(plan.stand());
            var delta = feet.subtract(owner.position());
            double angle = Math.toDegrees(Math.acos(delta.z / delta.horizontalDistance()));
            check(path.concealed(Vec3.atBottomCenterOf(plan.start())) && path.eyesVisible(feet)
                    && Double.isFinite(path.cover(plan.stand()).cost()), "safe directed entrance " + mode);
            if (mode == WatcherPlacement.Mode.BEHIND) check(angle >= 100 && angle <= 160, "rear arc");
            if (mode == WatcherPlacement.Mode.PERIPHERAL) check(angle >= 60 && angle <= 100, "peripheral arc");
            if (mode == WatcherPlacement.Mode.TARGETED) check(feet.distanceTo(target) <= 8, "target radius");
        }
        check(Watcher.find(owner, 40, WatcherReveal.Kind.STEP, search.directed(WatcherPlacement.behind(5)),
                options()).plan() == null, "skip a walk that cannot finish before release");
        owner.snapTo(at, 0, 0);
        System.out.println("NIGHTCHECK OK directional watcher placement, cover and reveal deadline");
    }

    private static void placement(ServerPlayer player,BlockPos at,List<Packet<?>> packets) {
        var level=player.level();
        player.snapTo(at,0,0);
        packets.clear();
        TestEvents.spawnFakePlayer(player,"Observer",40,true);
        TestEvents.spawnFakePlayer(player,"Observer",14,true);
        check(packets.isEmpty() && TestEvents.watchers(player)==0,"skip exposed spawns");
        var path=new WatcherPath(player,options());
        var start=at.south(24);
        var obstacle=start.south();
        try {
            for(int i=0;i<3;i++) level.setBlock(obstacle.above(i),Blocks.GLASS.defaultBlockState(),Block.UPDATE_NONE);
            check(!Double.isFinite(path.cover(start).cost()) && find(player,40).plan()==null,"glass cannot hide a watcher");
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
        var saved=PlayerEvents.of(player).random;
        var level=player.level();
        var cover=at.east(5).above();
        var previous=level.getBlockState(cover);
        try {
            PlayerEvents.of(player).random=RandomSource.create(423);
            placement(player,at,packets);
            elevation(player,at,packets);
            narrowCover(player,at,packets);
            reveal(player,at,packets);
            entrances(player,at,packets);
            retryArrival(player,at,packets);
            pursuit(player,at,packets);
            trunks(player,at,true);
            var path=new WatcherPath(player,options());
            for (int trial=0;trial<64;trial++) {
                player.snapTo(at,trial*37,trial%3*50-50);
                var plan=java.util.Objects.requireNonNull(find(player,40).plan());
                var pos=plan.stand();
                check(path.concealed(Vec3.atBottomCenterOf(plan.start())),"starts fully hidden");
                check(path.cover(pos).cost()<=5,"reachable nearby cover for every spawn");
                var route=new java.util.ArrayDeque<BlockPos>();
                check(path.plan(pos,route) && route.size()<=5 &&
                        path.concealed(Vec3.atBottomCenterOf(route.getLast())),"escape ends behind cover");
                var delta=Vec3.atBottomCenterOf(pos).subtract(player.position());
                check(Vec3.atBottomCenterOf(plan.start()).distanceTo(player.position())>=20,"hidden start at least 20 away");
                check(delta.length()>=20 && delta.length()<=40 && level.isLoaded(pos),"loaded, in range");
            }
            player.snapTo(at,0,0);
            directedPlacement(player, at);
            var styles=new HashSet<WatcherReveal.Kind>();
            for (int trial=0;trial<32;trial++) {
                var plan=java.util.Objects.requireNonNull(find(player,40).plan());
                styles.add(plan.kind());
                var direction=Vec3.atBottomCenterOf(plan.stand()).subtract(player.position()).normalize();
                check(player.getLookAngle().dot(direction)>Math.cos(Math.toRadians(25)),
                        "prefer near-aim entrance over side and rear trunks");
            }
            check(styles.size()>=2,"vary reveal while preserving valid placement");
            System.out.println("NIGHTCHECK OK 32 stationary searches near crosshair with varied reveals");
            var open=Watcher.atmosphere(level,at.east(4));
            level.setBlock(cover,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            check(Watcher.atmosphere(level,at.east(4))>open,"wall preference");
            level.setBlock(cover,Blocks.OAK_LOG.defaultBlockState(),Block.UPDATE_NONE);
            check(Watcher.atmosphere(level,at.east(4))>open,"tree preference");
            level.setBlock(cover,previous,Block.UPDATE_NONE);
            player.snapTo(at.above(34),0,0);
            check(find(player,40).plan()==null,"no unsupported or forward fallback");
            player.snapTo(at,0,0);
            System.out.println("NIGHTCHECK OK 64 watcher bearings, loaded terrain, cover and no unsupported fallback");

            var end=standing(player,packets,40);
            trunks(player,at,false);
            Vec3 start=player.position();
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
                check(TestEvents.watchers(player)==1 && packets.isEmpty(),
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
            var near=end.subtract(dir.scale(11.9));
            player.snapTo(near.x,near.y,near.z,0,0);
            PlayerEvents.tick();
            check(packets.stream().anyMatch(ClientboundMoveEntityPacket.PosRot.class::isInstance),"immediate proximity flight");
            player.setYRot((float)Math.toDegrees(Math.atan2(dir.x,-dir.z)));
            for(int i=0;i<40;i++) PlayerEvents.tick();
            check(TestEvents.watchers(player)==0
                    && packets.stream().anyMatch(ClientboundPlayerInfoRemovePacket.class::isInstance),
                    "proximity dismissal cleans private profile");
            System.out.println("NIGHTCHECK OK watcher tracking, stationary packet budget and close approach");

            player.snapTo(at,0,0);
            trunks(player,at,true);
            var durations=new HashSet<Integer>();
            for (int trial=0;trial<6;trial++) {
                var look=standing(player,packets,40);
                player.setYRot((float)Math.toDegrees(Math.atan2(look.x-player.getX(),player.getZ()-look.z)));
                int elapsed=0;
                while (TestEvents.watchers(player)>0 && elapsed<=1200) {
                    PlayerEvents.tick();
                    elapsed++;
                }
                check(elapsed>=599 && elapsed<=1200,"unseen lifetime");
                player.snapTo(at,0,0);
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
            if (PlayerEvents.find(player) != null) PlayerEvents.find(player).random = saved;
            level.setBlock(cover,previous,Block.UPDATE_NONE);
            PlayerEvents.stop(player);
            player.snapTo(at,0,0);
            packets.clear();
        }
    }

    private static void elevation(ServerPlayer owner,BlockPos at,List<Packet<?>> packets) {
        var level=owner.level();
        var old=new java.util.HashMap<BlockPos,net.minecraft.world.level.block.state.BlockState>();
        java.util.function.BiConsumer<BlockPos,Block> put=(pos,block)->{
            old.putIfAbsent(pos,level.getBlockState(pos));
            level.setBlock(pos,block.defaultBlockState(),Block.UPDATE_NONE);
        };
        Runnable restore=()->old.forEach((pos,state)->level.setBlock(pos,state,Block.UPDATE_NONE));
        var path=new WatcherPath(owner,options());
        var ghost=new ServerPlayer(level.getServer(),level,
                new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"Observer"),
                net.minecraft.server.level.ClientInformation.createDefault());
        try {
            check(options().radius()==50,"default radius 50");
            // Two sides of an isolated high ledge. Keep the lower test floor
            // below the search volume when testing a negative difference.
            for(int dy:new int[]{15,-15,16,-16}) {
                var base=at.above(20);
                owner.snapTo(base,0,0);
                var wall=base.south(46).above(dy);
                for(int x=-3;x<=3;x++) for(int z=-1;z<=3;z++)
                    put.accept(wall.offset(x,-1,z),Blocks.STONE);
                for(int i=0;i<4;i++) put.accept(wall.above(i),Blocks.STONE);
                var site=find(owner,50);
                if(Math.abs(dy)==15) {
                    check(site.plan()!=null,"find ledge at "+dy+" "+site.reason());
                    check(site.plan().stand().getY()==wall.getY() && path.concealed(Vec3.atBottomCenterOf(site.plan().start())),
                            "ledge route starts concealed at "+dy);
                    check(find(owner,40).plan()==null,"outside former range");
                } else check(site.plan()==null,"reject ledge at "+dy);
                restore.run();
            }
            System.out.println("NIGHTCHECK OK watcher ledges beyond 40, accepts +/-15 and rejects +/-16");

            owner.snapTo(at,0,0);
            var hidden=at.south(25);
            var open=hidden.east();
            for(int i=0;i<3;i++) put.accept(hidden.north().above(i),Blocks.STONE);
            put.accept(open,Blocks.STONE);
            // Two clear blocks over the upper floor, no room for a jump arc.
            put.accept(open.above(3),Blocks.STONE);
            put.accept(hidden.above(3),Blocks.STONE);
            var plan=WatcherReveal.plan(owner,path,open.above(),50,WatcherReveal.Kind.STEP);
            check(plan!=null && plan.start().equals(hidden),"climb from behind cover");
            var start=Vec3.atBottomCenterOf(hidden);
            ghost.absSnapTo(start.x,start.y,start.z);
            var reveal=new WatcherReveal(owner,plan,options());
            put.accept(hidden.above(2),Blocks.STONE);
            check(path.neighbor(hidden,1,0)==null && reveal.tick(owner,ghost)==WatcherReveal.Result.FLEE
                    && ghost.position().equals(start),"blocked headroom interrupts ascent");
            put.accept(hidden.above(2),Blocks.AIR);
            put.accept(open.above(),Blocks.STONE);
            check(path.neighbor(hidden,1,0)==null,"no climbing a two-block wall");
            put.accept(open.above(),Blocks.AIR);
            var codec=new VecDeltaCodec();
            codec.setBase(start);
            for(int i=1;i<=9;i++) {
                packets.clear();
                var result=reveal.tick(owner,ghost);
                check(result==(i==9 ? WatcherReveal.Result.STAND : WatcherReveal.Result.WALKING),"step timing "+i);
                var packet=packets.stream().filter(ClientboundMoveEntityPacket.PosRot.class::isInstance)
                        .map(ClientboundMoveEntityPacket.PosRot.class::cast).findFirst().orElseThrow();
                var pos=packet.getPositionDelta().decode(codec).endPosition();
                check(packet.isOnGround() && pos.y>=codec.getBase().y && pos.y<=start.y+1
                        && pos.distanceTo(ghost.position())<0.001 && level.noCollision(ghost,ghost.getBoundingBox()),
                        "grounded step packet "+i);
                codec.setBase(pos);
            }
            check(ghost.position().equals(Vec3.atBottomCenterOf(open.above())),"finish on raised floor");
            // Raise the hiding spot instead and require a grounded uphill escape.
            put.accept(open,Blocks.AIR);
            put.accept(hidden,Blocks.STONE);
            put.accept(hidden.south(),Blocks.STONE);
            put.accept(open.south(),Blocks.STONE);
            var origin=Vec3.atBottomCenterOf(open);
            ghost.absSnapTo(origin.x,origin.y,origin.z);
            var run=new WatcherEscape(owner,ghost,options());
            boolean gone=false;
            for(int i=0;i<16 && !gone;i++) {
                packets.clear();
                gone=run.tick();
                for(var packet:packets) if(packet instanceof ClientboundMoveEntityPacket.PosRot move)
                    check(move.isOnGround() && ghost.getY()==origin.y+1 && level.noCollision(ghost,ghost.getBoundingBox()),
                            "grounded escape under ceiling");
            }
            check(gone && ghost.getY()==origin.y+1 && path.concealed(ghost.position()),"step up into cover");
            System.out.println("NIGHTCHECK OK grounded entrance and escape steps, low ceiling, blocked headroom and two-block wall");
        } finally {
            restore.run();
            owner.snapTo(at,0,0);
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
                owner.snapTo(at,0,0);
                var start=Vec3.atBottomCenterOf(diagonal ? at.south(12).east(12) : at.south(17));
                var chase=start.subtract(origin).normalize();
                var watcher=new Watcher(options(), PlayerEvents.random(owner));
                ghost.absSnapTo(start.x,start.y,start.z);
                var codec=new VecDeltaCodec();
                codec.setBase(start);
                int moves=0;
                double covered=0,firstGap=0;
                for(int tick=0;tick<68;tick++) {
                    var pos=origin.add(chase.scale(tick*5.612/20));
                    owner.snapTo(pos.x,pos.y,pos.z,diagonal ? -15 : 30,0);
                    packets.clear();
                    check(!watcher.expired(owner,ghost),"watcher stays visible during pursuit");
                    var steps=packets.stream().filter(ClientboundMoveEntityPacket.PosRot.class::isInstance)
                            .map(ClientboundMoveEntityPacket.PosRot.class::cast).toList();
                    double gap=ghost.position().distanceTo(pos);
                    check(gap>5.6,"sprinting viewer never reaches watcher, gap "+gap);
                    if(steps.isEmpty()) {
                        check(moves==0 && gap>12,"sprint outside radius leaves watcher alone");
                        continue;
                    }
                    if(moves==0) check(start.distanceTo(pos)<=12,"pursuit begins only at 12 blocks");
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
            var waiting=new Watcher(options(), PlayerEvents.random(owner));
            ghost.absSnapTo(origin.x,origin.y,origin.z+18);
            for(int i=0;i<8;i++) {
                owner.snapTo(origin.x+i*0.28,origin.y,origin.z,0,0);
                check(!waiting.expired(owner,ghost) && ghost.getZ()==origin.z+18,"sideways sprint with camera facing watcher");
            }
            owner.snapTo(origin.x+2,origin.y,origin.z-0.28,0,0);
            check(!waiting.expired(owner,ghost) && ghost.getZ()==origin.z+18,"sprint away during gaze pause");
            owner.snapTo(origin.x+2,origin.y,origin.z,180,0);
            check(!waiting.expired(owner,ghost) && ghost.getZ()==origin.z+18,"direct sprint does not override gaze pause");
            owner.setSprinting(false);
            owner.snapTo(at,180,0);
            ghost.absSnapTo(origin.x,origin.y,origin.z+14);
            var boundary=new Watcher(options(), PlayerEvents.random(owner));
            owner.snapTo(origin.x,origin.y,origin.z+1.99,180,0);
            check(!boundary.expired(owner,ghost) && ghost.getZ()==origin.z+14,"walking outside 12 blocks");
            owner.snapTo(origin.x,origin.y,origin.z+2,180,0);
            check(!boundary.expired(owner,ghost) && ghost.getZ()>origin.z+14,"exactly 12 blocks even facing away");
            System.out.println("NIGHTCHECK OK watcher flees at 12, ignores sprint outside 12 and preserves gaze pause");
            System.out.println("NIGHTCHECK OK watcher outruns sprint on straight and diagonal routes through replanning");
        } finally {
            owner.setSprinting(wasSprinting);
            owner.snapTo(at,0,0);
            packets.clear();
        }
    }

    private static void retryArrival(ServerPlayer owner,BlockPos at,List<Packet<?>> packets) {
        try (var config = new TestSettings()) {
            config.only("watcher").apply();
            var events = EventRuntime.of(owner);
            owner.snapTo(at,0,0);
            packets.clear();
            var attempt = events.request(EventId.WATCHER, EventCause.NATURAL);
            check(attempt.queued() && events.pacing.available(),"pending search spends no grace in open field");
            trunks(owner,at,true);
            for (int i=0;i<79;i++) { PlayerEvents.tick(); check(attempt.queued(),"no early automatic retry"); }
            PlayerEvents.tick();
            check(attempt.started() && TestEvents.watchers(owner)==1
                    && packets.stream().anyMatch(ClientboundAddEntityPacket.class::isInstance),"retry spawns immediately");
            System.out.println("NIGHTCHECK OK automatic watcher retries when cover becomes available");
        } finally {
            PlayerEvents.stop(owner);
            trunks(owner,at,false);
            packets.clear();
        }
    }

    private static void reveal(ServerPlayer owner,BlockPos at,List<Packet<?>> packets) {
        var level=owner.level();
        var path=new WatcherPath(owner,options());
        var stand=at.south(25);
        boolean sprinting=owner.isSprinting();
        var old=new java.util.HashMap<BlockPos,net.minecraft.world.level.block.state.BlockState>();
        var ghost=new ServerPlayer(level.getServer(),level,
                new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"Observer"),
                net.minecraft.server.level.ClientInformation.createDefault());
        try {
            int[] weights=new int[3];
            for(int i=0;i<10;i++) weights[options().reveals().select(i)]++;
            check(java.util.Arrays.equals(weights,new int[]{5,3,2}),"50/30/20 arrival weights");
            owner.snapTo(at,55,0);
            for(int x:new int[]{-2,2}) for(int y=0;y<2;y++) {
                var p=at.offset(x,y,24);
                old.put(p,level.getBlockState(p));
                level.setBlock(p,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            }
            owner.snapTo(at.south(5),0,0);
            var boundary=WatcherReveal.plan(owner,path,stand,20,WatcherReveal.Kind.STEP);
            check(boundary!=null && Vec3.atBottomCenterOf(boundary.stand()).distanceTo(owner.position())==20,
                    "exactly 20 blocks is allowed");
            owner.snapTo(owner.getX(),owner.getY(),owner.getZ()+0.01,0,0);
            check(WatcherReveal.plan(owner,path,stand,40,WatcherReveal.Kind.STEP)==null,"19.99 blocks is too close");
            System.out.println("NIGHTCHECK OK watcher entrance allowed at 20 and rejected at 19.99");
            owner.snapTo(at,0,0);
            for(var kind:List.of(WatcherReveal.Kind.STEP,WatcherReveal.Kind.PASS,WatcherReveal.Kind.PEEK)) {
                var plan=WatcherReveal.plan(owner,path,stand,40,kind);
                check(plan!=null && plan.kind()==kind,"find two-pillar route "+kind);
                var start=Vec3.atBottomCenterOf(plan.start());
                ghost.absSnapTo(start.x,start.y,start.z);
                var watcher=new Watcher(options(), PlayerEvents.random(owner));
                watcher.reveal=new WatcherReveal(owner,plan,options());
                check(path.concealed(ghost.position()),"spawn behind pillar");
                boolean seen=false,removed=false;
                for(int tick=1;tick<=150;tick++) {
                    packets.clear();
                    var previous=ghost.position();
                    removed=watcher.expired(owner,ghost);
                    if(tick<=3) check(Math.abs(previous.distanceTo(ghost.position())-kind.speed*(0.6+tick*0.1))<1e-6,
                            "first tick movement and acceleration "+kind);
                    check(ghost.position().distanceTo(owner.position())>=20 && level.noCollision(ghost,ghost.getBoundingBox()),
                            "arrival stays clear and at least 20 blocks away");
                    check(previous.distanceTo(ghost.position())<=kind.speed+0.001,"natural walk to reveal");
                    if(!path.concealed(ghost.position())) seen=true;
                    if(removed || kind!=WatcherReveal.Kind.PASS && watcher.reveal==null) break;
                }
                check(seen,"visible interval "+kind);
                if(kind==WatcherReveal.Kind.PASS) {
                    check(plan.route().stream().allMatch(pos -> pos.getZ()==stand.getZ()),"prefer a straight crossing");
                    check(removed && !plan.start().equals(plan.end()) && path.concealed(ghost.position())
                            && ghost.blockPosition().equals(plan.end()),"cross to different cover then disappear");
                } else {
                    check(!removed && watcher.reveal==null && owner.hasLineOfSight(ghost),"eyes exposed "+kind);
                    if(kind==WatcherReveal.Kind.STEP) check(ghost.blockPosition().equals(stand),"walk all the way out");
                    else check(path.partial(ghost.position()),"head, shoulder and torso partially hidden");
                }
            }
            for (int scenario=0;scenario<4;scenario++) {
                owner.snapTo(at,55,0);
                var plan=WatcherReveal.plan(owner,path,stand,40,WatcherReveal.Kind.PASS);
                var start=Vec3.atBottomCenterOf(plan.start());
                ghost.absSnapTo(start.x,start.y,start.z);
                ghost.setSprinting(false);
                var watcher=new Watcher(options(), PlayerEvents.random(owner));
                watcher.reveal=new WatcherReveal(owner,plan,options());
                for(int i=0;i<32 && !owner.hasLineOfSight(ghost);i++)
                    check(!watcher.expired(owner,ghost),"crossing starts normally");
                check(owner.hasLineOfSight(ghost),"player sees crossing");
                var now=ghost.position();
                switch (scenario) {
                    case 0 -> owner.snapTo(at,0,0);
                    case 1 -> owner.snapTo(at.south(14),55,0);
                    case 2 -> {
                        owner.setSprinting(true);
                        owner.snapTo(owner.getX(),owner.getY(),owner.getZ()+0.28,55,0);
                    }
                    case 3 -> owner.snapTo(at.south(2),55,0);
                }
                check(!watcher.expired(owner,ghost),"no disappearance mid-walk");
                owner.setSprinting(false);
                if (scenario==0) check(ghost.position().equals(now) && watcher.reveal==null,"stop when aimed at");
                else if (scenario==2 || scenario==3) check(watcher.reveal!=null && !ghost.isSprinting(),"walk or sprint outside radius");
                else check(ghost.isSprinting() && watcher.reveal==null,"immediate flight during crossing "+scenario);
            }
            owner.snapTo(at,55,0);
            packets.clear();
            check(!TestEvents.spawnFakePlayer(owner,null,19,false) && packets.isEmpty(),"no spawn within 19 blocks");
            check(TestEvents.spawnFakePlayer(owner,null,40,false) && packets.stream().anyMatch(ClientboundAddEntityPacket.class::isInstance),
                    "immediate named starer");
            PlayerEvents.stop(owner);
            check(packets.stream().anyMatch(ClientboundRemoveEntitiesPacket.class::isInstance),"stop before first step");
            System.out.println("NIGHTCHECK OK immediate on-axis step, pass, peek, turn, walking, sprint, proximity and stop");
        } finally {
            owner.setSprinting(sprinting);
            old.forEach((pos,state)->level.setBlock(pos,state,Block.UPDATE_NONE));
            PlayerEvents.stop(owner);
            owner.snapTo(at,0,0);
            packets.clear();
        }
    }

    private static void narrowCover(ServerPlayer owner,BlockPos at,List<Packet<?>> packets) {
        var level=owner.level();
        var path=new WatcherPath(owner,options());
        var old=new java.util.HashMap<BlockPos,net.minecraft.world.level.block.state.BlockState>();
        var ghost=new ServerPlayer(level.getServer(),level,
                new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"Observer"),
                net.minecraft.server.level.ClientInformation.createDefault());
        try {
            var pillar=at.south(24);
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
            var run=new WatcherEscape(owner,ghost,options());
            int hidden=0;
            boolean gone=false;
            for(int i=0;i<32 && !gone;i++) {
                hidden=path.concealed(ghost.position()) ? hidden+1 : 0;
                gone=run.tick();
                check(ghost.getY()==origin.y && level.noCollision(ghost,ghost.getBoundingBox()),"stay on foot around pillar");
            }
            check(gone && hidden==3,"disappear after brief pillar cover");
            for(boolean preview:new boolean[]{true,false}) {
                owner.snapTo(at,preview ? 55 : 180,0);
                for(int trial=0;trial<12;trial++) {
                    var spot=java.util.Objects.requireNonNull(find(owner,preview?30:40).plan()).stand();
                    var escape=path.cover(spot);
                    check(!escape.drop() && escape.cost()<=5 && spot.getY()==at.getY(),"spawn by pillar instead of pit");
                }
            }
            old.forEach((pos,state)->level.setBlock(pos,state,Block.UPDATE_NONE));
            // The only cover is one column, viewed from different angles.
            for(int x=0;x<=24;x++) {
                int z=(int)Math.round(Math.sqrt(576-x*x));
                var wall=at.offset(x,0,z);
                for(var pos:List.of(wall,wall.above())) {
                    old.put(pos,level.getBlockState(pos));
                    level.setBlock(pos,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
                }
                float yaw=(float)Math.toDegrees(Math.atan2(-x,z));
                for(boolean preview:new boolean[]{true,false}) {
                    owner.snapTo(at,yaw,0);
                    var ahead=find(owner,preview?30:40).plan();
                    check(ahead!=null && path.concealed(Vec3.atBottomCenterOf(ahead.start())),
                            "full cover when aimed at pillar "+x+","+z);
                    owner.snapTo(at,preview ? yaw+60 : yaw+180,0);
                    var spot=find(owner,preview?30:40);
                    check(spot.plan()!=null && spot.plan().start().getY()==at.getY(),"single pillar at "+x+","+z+" preview="+preview);
                }
                old.forEach((pos,state)->level.setBlock(pos,state,Block.UPDATE_NONE));
            }
            System.out.println("NIGHTCHECK OK two-block pillar directly ahead at 25 angles, brief concealment and priority over pit");
        } finally {
            old.forEach((pos,state)->level.setBlock(pos,state,Block.UPDATE_NONE));
            packets.clear();
            owner.snapTo(at,0,0);
        }
    }

    private static void entrances(ServerPlayer owner,BlockPos at,List<Packet<?>> packets) {
        var level=owner.level();
        var path=new WatcherPath(owner,options());
        var old=new java.util.HashMap<BlockPos,net.minecraft.world.level.block.state.BlockState>();
        java.util.function.BiConsumer<BlockPos,net.minecraft.world.level.block.state.BlockState> put=(pos,state)->{
            old.putIfAbsent(pos,level.getBlockState(pos));
            level.setBlock(pos,state,Block.UPDATE_NONE);
        };
        java.util.function.Consumer<BlockPos> wall=pos->{
            put.accept(pos,Blocks.STONE.defaultBlockState());
            put.accept(pos.above(),Blocks.STONE.defaultBlockState());
        };
        java.util.function.BiConsumer<BlockPos,net.minecraft.world.level.block.state.BlockState> panel=(pos,state)->{
            put.accept(pos,state);
            put.accept(pos.above(),state.setValue(DoorBlock.HALF,DoubleBlockHalf.UPPER));
        };
        Runnable restore=()->old.forEach((pos,state)->level.setBlock(pos,state,Block.UPDATE_NONE));
        var oak=Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING,Direction.NORTH);
        var door=at.south(25);
        try {
            PlayerEvents.stop(owner);
            owner.snapTo(at,0,0);
            wall.accept(door);
            var turn=WatcherReveal.plan(owner,path,door.north().east(),50,WatcherReveal.Kind.STEP);
            check(turn!=null && turn.route().size()>=4 && turn.start().equals(door.south()),"bend around a corner");
            restore.run();
            wall.accept(door.east(8));
            wall.accept(door.west(1));
            wall.accept(door.west(5));
            var saved=PlayerEvents.of(owner).random;
            try {
                long seed=0;
                while (WatcherReveal.roll(options().reveals(),RandomSource.create(seed))!=WatcherReveal.Kind.PASS) seed++;
                PlayerEvents.of(owner).random=RandomSource.create(seed);
                var crossing=find(owner,50).plan();
                check(crossing.kind()==WatcherReveal.Kind.PASS && crossing.stand().getX()<at.getX(),
                        "natural pass searches past a more highly ranked single pillar");
            } finally { if (PlayerEvents.find(owner) != null) PlayerEvents.find(owner).random = saved; }
            restore.run();
            wall.accept(door.east(8));
            wall.accept(door.west(8));
            var first=find(owner,50,WatcherReveal.Kind.STEP).plan();
            var search=WatcherSession.KEY.of(owner).search(EventId.WATCHER, false);
            long now=level.getGameTime();
            search.remember(first, now, options());
            var second=find(owner,50,WatcherReveal.Kind.STEP).plan();
            check(first.start().distSqr(second.start())>16,"prefer fresh cover");
            var expired=new Watcher.Search();
            expired.remember(first, now-2400, options());
            expired.begin(owner,50,WatcherReveal.Kind.STEP);
            check(expired.penalty(first.start())==0,"reuse cover after two minutes");
            PlayerEvents.stop(owner);
            restore.run();

            wall.accept(door.east());
            wall.accept(door.west());
            panel.accept(door,Blocks.IRON_DOOR.defaultBlockState());
            check(find(owner,50,WatcherReveal.Kind.DOOR).plan()==null,"never open iron for an entrance");
            panel.accept(door,oak.setValue(DoorBlock.OPEN,true));
            check(find(owner,50,WatcherReveal.Kind.DOOR).plan()==null,"forced opening needs a closed door");
            panel.accept(door,oak);
            put.accept(door.south(),Blocks.STONE.defaultBlockState());
            check(find(owner,50,WatcherReveal.Kind.DOOR).plan()==null,"blocked approach");
            put.accept(door.south(),Blocks.AIR.defaultBlockState());
            // Twelve better-ranked doors lack a walkable approach. The
            // second check must reach the valid door with a stationary viewer.
            for(int x=5;x<=16;x++) {
                var bad=at.offset(x,0,30);
                panel.accept(bad,oak);
                put.accept(bad.south(),Blocks.STONE.defaultBlockState());
            }
            packets.clear();
            try {
                var op=owner.createCommandSourceStack().withPermission(net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER);
                check(level.getServer().getCommands().getDispatcher().execute("horror watcher door",op)==1,
                        "door test request accepted");
            } catch(com.mojang.brigadier.exceptions.CommandSyntaxException e) {
                throw new AssertionError(e);
            }
            for(int i=0;i<99;i++) PlayerEvents.tick();
            check(TestEvents.watchers(owner)==0,"first door batch exhausted");
            PlayerEvents.tick();
            check(TestEvents.watchers(owner)==1,"stationary retry finds the next door");
            var spawn=packets.stream().filter(ClientboundAddEntityPacket.class::isInstance)
                    .map(ClientboundAddEntityPacket.class::cast).findFirst().orElseThrow();
            var codec=new VecDeltaCodec();
            codec.setBase(new Vec3(spawn.getX(),spawn.getY(),spawn.getZ()));
            check(path.concealed(codec.getBase()),"door spawn is concealed");
            for(int i=0;i<33;i++) {
                PlayerEvents.tick();
                check(level.getBlockState(door)==oak && !level.getBlockState(door.above()).getValue(DoorBlock.OPEN),
                        "real door stays shut");
            }
            int updates=0,sounds=0;
            for(var pkt:packets) {
                if(pkt instanceof ClientboundBlockUpdatePacket block) {
                    check(block.getBlockState().getValue(DoorBlock.OPEN)==(updates<2),"open before close");
                    if(updates==2) check(codec.getBase().z<door.getZ(),"close behind watcher");
                    updates++;
                } else if(pkt instanceof ClientboundMoveEntityPacket.PosRot move) {
                    var to=move.getPositionDelta().decode(codec).endPosition();
                    if(to.z<door.getZ()+1.3 && to.z>door.getZ()-0.3) check(updates==2,"door open during crossing");
                    codec.setBase(to);
                } else if(pkt instanceof ClientboundSoundPacket) sounds++;
            }
            check(updates==4 && sounds==2 && codec.getBase().distanceTo(Vec3.atBottomCenterOf(door.north()))<0.001,
                    "walk out through a private door, close both halves and stand "+updates+" "+sounds+" "+codec.getBase());
            System.out.println("NIGHTCHECK OK bent entrance, fresh cover, stationary search batches and private door entrance");
        } finally {
            PlayerEvents.stop(owner);
            restore.run();
            packets.clear();
            owner.snapTo(at,0,0);
        }
    }

    private static void doors(ServerPlayer owner,BlockPos at,List<Packet<?>> packets) {
        var level=owner.level();
        owner.snapTo(at,0,0);
        var path=new WatcherPath(owner,options());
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
                TestEvents.watch(owner,ghost);
                packets.clear();
                for(int i=0;i<70 && TestEvents.watchers(owner)>0;i++) {
                    PlayerEvents.tick();
                    check(level.getBlockState(door)==state && level.getBlockState(door.above())==top,
                            "watcher never changes the world door");
                }
                check(ghost.getZ()>door.getZ()+1 && TestEvents.watchers(owner)==0,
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
                TestEvents.watch(owner,ghost);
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
        var path=new WatcherPath(owner,options());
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
                        check(find(owner,preview?30:40).plan()==null,"no walk out of bottomless pit");
                    }
                    owner.snapTo(at,0,0);
                }
                ghost.absSnapTo(origin.x,origin.y,origin.z);
                var run=new WatcherEscape(owner,ghost,options());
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
            var watched=new WatcherEscape(owner,ghost,options());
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
        var start=at.south(16);
        var wall=at.south(17).east(2);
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
                    var waiting=new Watcher(options(), PlayerEvents.random(owner));
                    int ticks=0;
                    while (ghost.position().equals(origin) && ticks++<1210)
                        check(!waiting.expired(owner,ghost),"timeout cannot remove a watcher behind glass");
                    check(ticks>=610 && ticks<=1210,"watcher flees on timeout through glass");
                    ghost.absSnapTo(origin.x,origin.y,origin.z);
                }
                var run=new WatcherEscape(owner,ghost,options());
                check(!run.tick() && ghost.position().distanceTo(origin)>0.1,"still visible past "+block);
                ghost.absSnapTo(origin.x,origin.y,origin.z);
            }
            level.setBlock(low,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            level.setBlock(low.above(),Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            var hiding=new WatcherEscape(owner,ghost,options());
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
            TestEvents.watch(owner,ghost);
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
                if (TestEvents.watchers(owner)==0) {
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
