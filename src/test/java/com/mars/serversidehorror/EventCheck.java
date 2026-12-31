package com.mars.serversidehorror;

import java.util.List;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.gameevent.GameEvent;
import static com.mars.serversidehorror.MimicSteps.Phase.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import static com.mars.serversidehorror.CommonClass.*;
import static com.mars.serversidehorror.EventId.*;

public final class EventCheck {
    private static void require(boolean ok,String message) {
        if (!ok) throw new AssertionError(message);
    }

    public static void run(ServerPlayer p,BlockPos at,List<ClientboundSoundPacket> sounds,
                           List<ClientboundAddEntityPacket> displays) throws InterruptedException {
        var saved=PlayerEvents.of(p).random;
        try {
            PlayerEvents.of(p).random=RandomSource.create(19);
            StuckDoorCheck.run(p,at,sounds);
            try (var config = new TestSettings()) {
                config.only("steps").apply();
                walks(p,at,sounds);
            }
            mimic(p,at,sounds);
            reveal(p,at,sounds,displays);
            placement(p,at,displays);
        } finally {
            if (PlayerEvents.find(p) != null) PlayerEvents.find(p).random = saved;
            p.snapTo(at,0,0);
            PlayerEvents.stop(p);
            sounds.clear();
            displays.clear();
        }
    }

    private static void walks(ServerPlayer p,BlockPos at,List<ClientboundSoundPacket> sounds) {
        for(int i=0;i<128;i++) {
            PlayerEvents.of(p).random = RandomSource.create(1000 + i);
            sounds.clear();
            require(TestEvents.fakeSteps(p),"random walk starts on flat terrain");
            for(int t=0;t<85;t++) PlayerEvents.tick();
            long nearby=sounds.stream().filter(q->p.distanceToSqr(q.getX(),q.getY(),q.getZ())<=64).count();
            require(sounds.size()>=4 && sounds.size()<=9 && nearby>=2,"walk length and audible section");
            PlayerEvents.stop(p);
        }
        System.out.println("NIGHTCHECK OK 128 walks, at least 4 steps and 2 within 8 blocks");
    }

    private static void move(ServerPlayer p, MimicSteps echo, boolean step) {
        p.snapTo(p.getX(),p.getY(),p.getZ()+0.2,0,0);
        p.setOnGround(true);
        if (step) p.level().gameEvent(GameEvent.STEP,p.position(),GameEvent.Context.of(p));
        echo.tick();
    }

    private static void mimic(ServerPlayer p,BlockPos at,List<ClientboundSoundPacket> sounds) {
        PlayerEvents.of(p).random = RandomSource.create(41491);
        var echo=MimicSteps.KEY.of(p);
        var durations=new java.util.HashSet<Integer>();
        var stops=new java.util.HashSet<Integer>();
        var shrieks=new java.util.HashSet<Integer>();
        int cancellations=0;
        for (int trial=0;trial<64;trial++) {
            sounds.clear();
            p.snapTo(at,0,0);
            p.setOnGround(true);
            require(EventRuntime.of(p).request(MIMIC, EventCause.MANUAL).accepted() && !EventRuntime.of(p).request(MIMIC, EventCause.MANUAL).accepted(),"one mimic sequence");
            for(int t=0;t<300;t++) {
                if(t<25) move(p,echo,false); else echo.tick();
            }
            require(echo.phase()==DELAYED && sounds.isEmpty(),"no distance-only steps in first 15s");
            int learning=0, close=0;
            do { echo.tick(); learning++; } while(echo.phase()==LEARNING && learning<=201);
            require(echo.phase()==CLOSE && learning-1>=150 && learning-1<=200,"7.5-10s improvement");
            int[] beats={2,9,14,23,31};
            do {
                close++;
                if (close<=35) {
                    int tick=close;
                    move(p,echo,java.util.Arrays.stream(beats).anyMatch(x->x==tick));
                    int expected=0;
                    for (int i=0;i<beats.length;i++) if (tick>=beats[i]+i%2) expected++;
                    require(sounds.size()==expected,"half-tick average behind irregular server steps");
                } else echo.tick();
            } while(echo.phase()==CLOSE && close<=151);
            require(echo.phase()==MATCHED && close>=100 && close<=150,"5-7.5s near sync");
            durations.add(learning+close);
            sounds.clear();
            for(int t=0;t<200;t++) echo.tick();
            require(sounds.isEmpty() && echo.phase()==MATCHED,"idle across phase boundary waits for a new stop");
            for(int i=1;i<=26;i++) {
                move(p,echo,i==3 || i==14 || i==21);
                int expected=(i>=3?1:0)+(i>=14?1:0)+(i>=21?1:0);
                require(sounds.size()==expected,"matched native step timing");
                if (i==3 || i==14 || i==21)
                    require(Math.abs(p.getZ()-sounds.getLast().getZ()-1.5)<0.13,"matched distance");
            }
            sounds.clear();
            if (trial%2==0) {
                echo.tick();
                echo.tick();
                if (echo.phase()==LAST_STEP) {
                    for(int i=0;i<12;i++) move(p,echo,i==1 || i==8);
                    require(sounds.size()==2 && echo.phase()==MATCHED,"resuming cancels pending finale");
                    sounds.clear();
                    cancellations++;
                } else require(echo.phase()==SHRIEK && sounds.size()==1,"two-tick stop fires on confirmation");
            }
            int tail=sounds.isEmpty()?0:2, shriek=0;
            for(int i=tail+1;i<=25;i++) {
                echo.tick();
                if (tail==0 && !sounds.isEmpty()) tail=i;
                if (shriek==0 && sounds.size()==2) shriek=i;
            }
            require(shriek-tail>=2 && shriek-tail<=3,"shriek follows by two or three ticks");
            shrieks.add(shriek-tail);
            require(!echo.active() && tail>=2 && tail<=5 && sounds.size()==2 && !Footsteps.busy(p),
                    "bounded ending with no rush");
            stops.add(tail);
            var foot=sounds.getFirst();
            var scare=sounds.getLast();
            require(Math.abs(p.getZ()-foot.getZ()-1)<0.13,"extra step closes to one block");
            require(foot.getSource()==SoundSource.BLOCKS && scare.getSource()==SoundSource.AMBIENT
                    && scare.getSound().value().equals(SoundEvents.SCULK_SHRIEKER_SHRIEK)
                    && foot.getX()==scare.getX() && foot.getZ()==scare.getZ(),"private cue at last step");
        }
        require(stops.size()==4 && shrieks.size()==2 && cancellations>0 && durations.size()>1,"independently varying timings");
        // Measure actual packet origins across every phase. Vanilla quantizes them to eighths.
        p.snapTo(at,0,0);
        sounds.clear();
        require(EventRuntime.of(p).request(MIMIC, EventCause.MANUAL).accepted(),"continuous approach");
        double previous=7, first=0;
        boolean middle=false, near=false;
        for (int t=0;t<670;t++) {
            int before=sounds.size();
            p.snapTo(p.getX(),p.getY(),p.getZ()+0.02,0,0);
            p.setOnGround(true);
            if (t%9==0) p.level().gameEvent(GameEvent.STEP,p.position(),GameEvent.Context.of(p));
            echo.tick();
            if (sounds.size()==before) continue;
            var packet=sounds.getLast();
            double gap=p.getZ()-packet.getZ();
            require(Math.abs(p.getX()-packet.getX())<0.13 && gap<=previous+0.13,"progressive approach");
            if (first==0) first=gap;
            if (echo.phase()==DELAYED) require(gap>=5 && gap<=7.13,"delayed range");
            if (echo.phase()==LEARNING) {
                middle=true;
                require(gap>=2.5 && gap<=5.13,"learning range");
            }
            if (echo.phase()==CLOSE) {
                near=true;
                require(gap>=1.5 && gap<=2.63,"near-sync range");
            }
            previous=gap;
        }
        require(first>6.8 && middle && near && Math.abs(previous-1.5)<0.13,"seven to 1.5 blocks");
        System.out.println("NIGHTCHECK OK progressive mimic distance, matched stride and one-block finale");
        PlayerEvents.stop(p);
        echo=MimicSteps.KEY.of(p);
        // Use the same stride spacing throughout the learning period and compare both ends.
        p.snapTo(at,0,0);
        sounds.clear();
        EventRuntime.of(p).request(MIMIC, EventCause.MANUAL).accepted();
        for(int i=0;i<300;i++) echo.tick();
        int earlySum=0, lateSum=0, earlyCount=0, lateCount=0;
        for(int i=0;i<150;i++) {
            int before=sounds.size();
            p.snapTo(p.getX(),p.getY(),p.getZ()+0.04,0,0);
            p.setOnGround(true);
            if (i%8==0) p.level().gameEvent(GameEvent.STEP,p.position(),GameEvent.Context.of(p));
            echo.tick();
            if (sounds.size()>before && i<48) { earlySum+=i%8; earlyCount++; }
            if (sounds.size()>before && i>=104) { lateSum+=i%8; lateCount++; }
        }
        require(earlyCount>=4 && lateCount>=4 && earlySum*lateCount>lateSum*earlyCount,
                "delay improves during continuous movement");
        PlayerEvents.stop(p);
        echo=MimicSteps.KEY.of(p);
        for(int trial=0;trial<40;trial++) {
            p.snapTo(at,0,0);
            sounds.clear();
            var run=EventRuntime.of(p).request(MIMIC, EventCause.MANUAL);
            require(run.started(),"start discovery test");
            for(int i=0;i<34;i++) {
                move(p,echo,i==0 || i==9 || i==17);
                if(i<2) require(sounds.isEmpty(),"noticeable early delay");
            }
            require(!sounds.isEmpty(),"initial following");
            for(int i=0;i<8;i++) echo.tick(); // let the stop sound finish
            sounds.clear();
            if (trial%4==0) {
                var wall=at.south(3);
                var level=p.level();
                var low=level.getBlockState(wall);
                var high=level.getBlockState(wall.above());
                try {
                    // A wall breaks a look already in progress and conceals a physical approach.
                    p.setYRot(180);
                    echo.tick();
                    echo.tick();
                    require(echo.active(),"two ticks are too brief even for a snap");
                    level.setBlock(wall,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
                    level.setBlock(wall.above(),Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
                    p.snapTo(p.getX(),p.getY(),p.getZ()-1.8,180,0);
                    p.setOnGround(true);
                    for(int i=0;i<10;i++) echo.tick();
                    require(echo.active(),"neither gaze nor approach through stone");
                } finally {
                    level.setBlock(wall,low,Block.UPDATE_NONE);
                    level.setBlock(wall.above(),high,Block.UPDATE_NONE);
                }
                for(int i=0;i<5;i++) echo.tick();
                require(echo.active(),"lost sight resets partial observation");
                echo.tick();
            } else if (trial%4==1) {
                // Slow turn through the yaw boundary is still a slow turn.
                for(int yaw=10;yaw<=140;yaw+=10) { p.setYRot(yaw); echo.tick(); }
                for(int yaw : new int[]{160,175,179,-179,-178}) { p.setYRot(yaw); echo.tick(); }
                require(echo.active(),"ordinary look requires six ticks");
                echo.tick();
            } else {
                p.setYRot(180);
                echo.tick();
                echo.tick();
                require(echo.active(),"brief pan ignored");
                p.setYRot(0);
                echo.tick();
                p.setYRot(180);
                echo.tick();
                echo.tick();
                require(echo.active(),"glances do not accumulate");
                echo.tick();
            }
            require(!echo.active() && run.discovered() && run.phase()==EventOutcome.Phase.COMPLETED
                    && !Footsteps.busy(p),"first confirmed look ends the mimic");
            for(int i=0;i<110;i++) move(p,echo,i%7==0);
            require(sounds.isEmpty(),"no resumption, retreat or shriek after discovery");
        }
        System.out.println("NIGHTCHECK OK mimic sight, cover, interrupted looks, fast and slow turns, yaw wrap and discovery");
        p.snapTo(at,0,0);
        EventRuntime.of(p).request(MIMIC, EventCause.MANUAL).accepted();
        move(p,echo,true);
        p.snapTo(at.north(4),0,0);
        echo.tick();
        for(int i=0;i<20;i++) echo.tick();
        require(!echo.active() && sounds.isEmpty(),"teleport clears pending steps");
        PlayerEvents.stop(p);
        p.snapTo(at,0,0);
        System.out.println("NIGHTCHECK OK 64 mimic finales, native step sync, all stop delays and quiet discovery");
    }

    public static void investigate(net.minecraft.commands.CommandSourceStack op, ServerPlayer guest, BlockPos at,
                                   List<net.minecraft.network.protocol.Packet<?>> packets,
                                   List<ClientboundSoundPacket> sounds) throws Exception {
        var player=op.getPlayerOrException();
        var commands=op.getServer().getCommands().getDispatcher();
        String target="horror target "+guest.getGameProfile().name()+" mimic";
        String key="events.mimic.tuning.";
        try (var config=new TestSettings()) {
            PlayerEvents.stopAll();
            config.isolate(MIMIC).set("events.mimic.enabled",false).apply();
            require(commands.execute("horror mimic",op)==0 && commands.execute(target,op)==0,"disabled mimic");
            config.set("events.mimic.enabled",true).set("graceDays",-1)
                    .set(key+"skipProbability",0)
                    .set(key+"jitterProbability",0).set(key+"minLagHalfTicks",8).set(key+"maxLagHalfTicks",8)
                    .set(key+"minStopDelayTicks",1).set(key+"maxStopDelayTicks",1).apply();
            for (boolean matched : new boolean[]{false,true}) {
                guest.snapTo(at.east(8),0,0);
                if (matched) require(commands.execute(target,op)==1,"target mimic");
                else require(EventRuntime.of(guest).request(MIMIC,EventCause.NATURAL).started(),"natural mimic");
                var echo=MimicSteps.KEY.of(guest);
                if (matched) for (int i=0;i<651;i++) echo.tick();
                sounds.clear();
                packets.clear();
                for (int i=0;i<5;i++) move(guest,echo,i==(matched?4:0));
                require(packets.size()==1 && packets.getFirst() instanceof ClientboundSoundPacket,"one echo before turning");
                // Reverse on a real STEP. A new echo lands before we have closed 1.5 blocks.
                for (int i=0;i<8;i++) {
                    guest.snapTo(guest.getX(),guest.getY(),guest.getZ()-0.2,0,0);
                    guest.setOnGround(true);
                    if (i==0 || i==7) guest.level().gameEvent(GameEvent.STEP,guest.position(),GameEvent.Context.of(guest));
                    echo.tick();
                    if (i==6) require(echo.active(),"1.4 blocks is short of discovery");
                }
                require(!echo.active() && !Footsteps.busy(guest),"walking across an echo discovers it despite new steps, matched="+matched);
                for (int i=0;i<12;i++) echo.tick();
                require(sounds.isEmpty() && packets.size()==2,"no finale, extra beat or sound for the issuer");
                PlayerEvents.stop(guest);
            }
            player.snapTo(at,0,0);
            require(commands.execute("horror mimic",op)==1,"self mimic");
            var echo=MimicSteps.KEY.of(player);
            for (int i=0;i<651;i++) echo.tick();
            move(player,echo,true);
            sounds.clear();
            packets.clear();
            player.setYRot(180);
            player.setXRot(35);
            echo.tick();
            echo.tick();
            require(echo.phase()==LAST_STEP && sounds.isEmpty(),"snap in progress holds the pending last step");
            echo.tick();
            require(!echo.active() && sounds.isEmpty() && packets.isEmpty(),"first look ends matched mimic quietly");
            player.snapTo(at,0,0);
            require(commands.execute("horror mimic",op)==1,"restart after discovery");
            for (int i=0;i<651;i++) echo.tick();
            move(player,echo,true);
            echo.tick();
            echo.tick();
            require(echo.phase()==SHRIEK,"final step leaves a pending shriek");
            sounds.clear();
            player.setYRot(180);
            player.setXRot(45);
            for (int i=0;i<8;i++) echo.tick();
            require(!echo.active() && sounds.isEmpty() && packets.isEmpty(),"investigating the last step cancels the shriek");
            System.out.println("NIGHTCHECK OK mimic walking investigation across echoes, matched looks and private ending");
        } finally {
            PlayerEvents.stop(player);
            PlayerEvents.stop(guest);
            guest.snapTo(at,0,0);
            player.snapTo(at,0,0);
            sounds.clear();
            packets.clear();
        }
    }

    private static void frame(EventRuntime runtime) {
        runtime.tick();
        PlayerEvents.tick();
    }

    private static void placement(ServerPlayer p, BlockPos at, List<ClientboundAddEntityPacket> displays)
            throws InterruptedException {
        PlayerEvents.stop(p);
        p.snapTo(at,0,0);
        var level = p.level();
        var added = new java.util.ArrayList<BlockPos>();
        try (var config = new TestSettings()) {
            config.isolate(JUMPSCARE).apply();
            PlayerEvents.of(p).random = RandomSource.create(831);
            var runtime = EventRuntime.of(p);
            var eye = p.getEyePosition();
            int left = 0, right = 0, middle = 0;
            double widest = 0;
            for (int n=0; n<48; n++) {
                displays.clear();
                var run = runtime.request(EventCatalog.scare(1), EventCause.MANUAL);
                require(run.started() && !displays.isEmpty(), "open distant flash");
                var xs = displays.stream().mapToDouble(ClientboundAddEntityPacket::getX).summaryStatistics();
                var zs = displays.stream().mapToDouble(ClientboundAddEntityPacket::getZ).summaryStatistics();
                double x = (xs.getMin() + xs.getMax()) * .5 - eye.x;
                double z = (zs.getMin() + zs.getMax()) * .5 - eye.z;
                double angle = Math.toDegrees(Math.atan2(x,z));
                if (angle < -18) left++;
                else if (angle > 18) right++;
                else middle++;
                widest = Math.max(widest, Math.abs(angle));
                require(displays.stream().allMatch(d -> eye.distanceToSqr(d.getX(),d.getY(),d.getZ()) >= 143.99
                        && eye.distanceToSqr(d.getX(),d.getY(),d.getZ()) <= 1600), "all pieces distant");
                for (int i=0; i<3; i++) PlayerEvents.tick();
                require(run.live(), "three full ticks");
                PlayerEvents.tick();
                require(!run.live(), "distant lifetime");
            }
            require(left >= 6 && right >= 6 && middle >= 6 && widest > 43 && widest < 47,
                    "distant sectors "+left+"/"+middle+"/"+right+" widest "+widest);
            System.out.println("NIGHTCHECK OK distant sectors "+left+"/"+middle+"/"+right+" widest "+widest);
            // A canopy at the far end of the open test floor casts the only deep shadow.
            for (var pos : BlockPos.betweenClosed(at.offset(-10,5,24),at.offset(10,5,44))) {
                if (!level.isEmptyBlock(pos)) continue;
                level.setBlock(pos,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
                added.add(pos.immutable());
            }
            LightningCheck.settleLight(p);
            int shade = level.getMaxLocalRawBrightness(at.offset(0,1,34));
            int open = level.getMaxLocalRawBrightness(at.offset(0,1,12));
            require(shade < open, "canopy lighting "+shade+" vs "+open);
            displays.clear();
            var binding = EventCatalog.scare(1);
            require(runtime.request(binding, EventCause.MANUAL).started(), "distant shadow flash");
            var pixel = displays.getFirst();
            var chosen = BlockPos.containing(pixel.getX(),pixel.getY(),pixel.getZ());
            int light = level.getMaxLocalRawBrightness(chosen);
            require(light<=shade+1 && pixel.getZ()-eye.z>28 && pixel.getZ()-eye.z<=40,
                    "darkest visible shadow over bright foreground "+chosen+" light "+light+" shade "+shade);
            require(runtime.scans.rays()<=256 && runtime.scans.used()<=8192, "bounded visibility search");
            for (int i=0; i<4; i++) PlayerEvents.tick();
            for (var pos : BlockPos.betweenClosed(at.offset(-9,0,8),at.offset(9,6,8))) {
                if (!level.isEmptyBlock(pos)) continue;
                level.setBlock(pos,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
                added.add(pos.immutable());
            }
            displays.clear();
            require(!runtime.request(binding, EventCause.MANUAL).accepted() && displays.isEmpty(),
                    "hidden darkness cannot win behind a wall");
            System.out.println("NIGHTCHECK OK visible dark canopy light "+light+" vs "+open);
        } finally {
            for (var pos : added) level.setBlock(pos,Blocks.AIR.defaultBlockState(),Block.UPDATE_NONE);
            LightningCheck.settleLight(p);
            PlayerEvents.stop(p);
        }
    }

    private static void reveal(ServerPlayer p,BlockPos at,List<ClientboundSoundPacket> sounds,
                              List<ClientboundAddEntityPacket> displays) {
        sounds.clear();
        displays.clear();
        var events=EventRuntime.of(p);
        var wall=at.south().above();
        var level=p.level();
        var previous=level.getBlockState(wall);
        try (var config = new TestSettings()) {
            config.only("jumpscare").set("pacing.graceSeconds",2).set("events.jumpscare.tuning.cueWithMask",true).apply();
            Jumpscares.setPool(p,"17");
            require(events.request(JUMPSCARE,EventCause.NATURAL).queued(),"natural reveal queued");
            config.set("events.jumpscare.oneIn",Integer.MAX_VALUE).apply();
            level.setBlock(wall,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            for(int i=0;i<35;i++) frame(events);
            require(displays.isEmpty() && sounds.isEmpty() && events.queued(JUMPSCARE),"waits at wall including sound");
            level.setBlock(wall,previous,Block.UPDATE_NONE);
            for(int i=0;i<18;i++) { p.setYRot(4*(i+1)); frame(events); }
            require(displays.isEmpty(),"rotation postponed");
            for(int i=0;i<18;i++) { p.snapTo(at.east(i%2),0,0); frame(events); }
            require(displays.isEmpty(),"motion postponed");
            p.snapTo(at,0,80);
            // Looking into the floor blocks the entire view.
            for(int i=0;i<24;i++) frame(events);
            require(events.queued(JUMPSCARE) && displays.isEmpty() && sounds.isEmpty(),"no fallback through floor");
            p.setXRot(-10);
            for(int i=0;i<6;i++) frame(events);
            require(displays.isEmpty(),"requires six steady intervals");
            frame(events);
            require(!displays.isEmpty() && sounds.size()==2 && !events.queued(JUMPSCARE),"single cue and reveal");
            for(int i=0;i<39;i++) frame(events);
            require(!events.pacing.available(),"grace period");
            frame(events);
            require(events.pacing.available(),"grace ends after reveal");
            System.out.println("NIGHTCHECK OK obstructed view, rotation, motion, single reveal and grace");
        } finally {
            level.setBlock(wall,previous,Block.UPDATE_NONE);
            Jumpscares.setPool(p,"default");
        }
    }
}
