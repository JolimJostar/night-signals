package com.mars.serversidehorror;

import java.util.List;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.gameevent.GameEvent;
import static com.mars.serversidehorror.MimicSteps.Phase.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import static com.mars.serversidehorror.CommonClass.*;
import static com.mars.serversidehorror.ServersideHorrorConfig.*;

public final class EventCheck {
    private static void require(boolean ok,String message) {
        if (!ok) throw new AssertionError(message);
    }

    public static void run(ServerPlayer p,BlockPos at,List<ClientboundSoundPacket> sounds,
                           List<ClientboundLevelParticlesPacket> dust) {
        var saved=random;
        try {
            random=RandomSource.create(19);
            StuckDoorCheck.run(p,at,sounds);
            walks(p,at,sounds);
            mimic(p,at,sounds);
            chain(p,at,sounds,dust);
        } finally {
            random=saved;
            p.snapTo(at,0,0);
            PlayerEvents.stop(p);
            sounds.clear();
            dust.clear();
        }
    }

    private static void walks(ServerPlayer p,BlockPos at,List<ClientboundSoundPacket> sounds) {
        for(int i=0;i<128;i++) {
            sounds.clear();
            require(fakeSteps(p),"random walk starts on flat terrain");
            for(int t=0;t<85;t++) Footsteps.tick();
            long nearby=sounds.stream().filter(q->p.distanceToSqr(q.getX(),q.getY(),q.getZ())<=64).count();
            require(sounds.size()>=4 && sounds.size()<=9 && nearby>=2,"walk length and audible section");
            Footsteps.stop(p);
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
        var echo=PlayerEvents.of(p).mimic;
        var durations=new java.util.HashSet<Integer>();
        var stops=new java.util.HashSet<Integer>();
        var shrieks=new java.util.HashSet<Integer>();
        int cancellations=0;
        for (int trial=0;trial<64;trial++) {
            sounds.clear();
            p.snapTo(at,0,0);
            p.setOnGround(true);
            require(echo.start() && !echo.start(),"one mimic sequence");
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
        require(echo.start(),"continuous approach");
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
        echo=PlayerEvents.of(p).mimic;
        // Use the same stride spacing throughout the learning period and compare both ends.
        p.snapTo(at,0,0);
        sounds.clear();
        echo.start();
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
        echo=PlayerEvents.of(p).mimic;
        int vanished=0, hidden=0;
        for(int trial=0;trial<40;trial++) {
            p.snapTo(at,0,0);
            sounds.clear();
            require(echo.start(),"start discovery test");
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
                    require(!echo.suspicious(),"two ticks are too brief even for a snap");
                    level.setBlock(wall,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
                    level.setBlock(wall.above(),Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
                    p.snapTo(p.getX(),p.getY(),p.getZ()-1.8,180,0);
                    p.setOnGround(true);
                    for(int i=0;i<10;i++) echo.tick();
                    require(echo.active() && !echo.suspicious(),"neither gaze nor approach through stone");
                } finally {
                    level.setBlock(wall,low,Block.UPDATE_NONE);
                    level.setBlock(wall.above(),high,Block.UPDATE_NONE);
                }
                for(int i=0;i<5;i++) echo.tick();
                require(!echo.suspicious(),"lost sight resets partial observation");
                echo.tick();
            } else if (trial%4==1) {
                // Slow turn through the yaw boundary is still a slow turn.
                for(int yaw=10;yaw<=140;yaw+=10) { p.setYRot(yaw); echo.tick(); }
                for(int yaw : new int[]{160,175,179,-179,-178}) { p.setYRot(yaw); echo.tick(); }
                require(!echo.suspicious(),"ordinary look requires six ticks");
                echo.tick();
            } else {
                p.setYRot(180);
                echo.tick();
                echo.tick();
                require(!echo.suspicious(),"brief pan ignored");
                p.setYRot(0);
                echo.tick();
                p.setYRot(180);
                echo.tick();
                echo.tick();
                require(!echo.suspicious(),"glances do not accumulate");
                echo.tick();
            }
            require(echo.active() && echo.suspicious() && sounds.isEmpty(),"first confirmed look freezes");
            for(int i=0;i<6;i++) echo.tick();
            require(echo.active() && echo.suspicious(),"holding a look counts only once");
            p.setYRot(0);
            echo.tick();
            if (trial%2==0) {
                p.setYRot(180);
                echo.tick();
                echo.tick();
                require(echo.suspicious(),"second look also needs minimum observation");
            } else {
                p.snapTo(p.getX(),p.getY(),p.getZ()-1.8,0,0);
                p.setOnGround(true);
            }
            echo.tick();
            require(!echo.active() || !echo.suspicious(),"second look or unobstructed approach discovers");
            if (echo.active()) {
                hidden++;
                for(int i=0;i<49;i++) move(p,echo,i%7==0);
                require(sounds.isEmpty(),"discovery silence for at least 2.5 seconds");
                for(int i=0;i<55;i++) echo.tick();
                p.snapTo(at,0,0);
                // Returning more than three blocks in one tick must cancel even a quiet mimic.
                echo.tick();
            } else vanished++;
            require(!echo.active() && sounds.isEmpty() && !Footsteps.busy(p),"no discovery rush or retreat");
        }
        require(vanished>0 && hidden>0,"both discovery outcomes");
        System.out.println("NIGHTCHECK OK mimic sight, cover, interrupted looks, fast and slow turns, yaw wrap and discovery");
        p.snapTo(at,0,0);
        echo.start();
        move(p,echo,true);
        p.snapTo(at.north(4),0,0);
        echo.tick();
        for(int i=0;i<20;i++) echo.tick();
        require(!echo.active() && sounds.isEmpty(),"teleport clears pending steps");
        PlayerEvents.stop(p);
        p.snapTo(at,0,0);
        System.out.println("NIGHTCHECK OK 64 mimic finales, native step sync, all stop delays and both discovery outcomes");
    }

    private static void chain(ServerPlayer p,BlockPos at,List<ClientboundSoundPacket> sounds,
                              List<ClientboundLevelParticlesPacket> dust) {
        sounds.clear();
        dust.clear();
        var events=PlayerEvents.of(p).events;
        var wall=at.south().above();
        var level=p.level();
        var previous=level.getBlockState(wall);
        boolean oldSteps=fake_steps_enable,oldMining=fake_mining_enable,oldWatcher=herobrine_starer_enable,
                oldJump=jumpscare_enable,oldSound=scary_sound_enable,oldMimic=mimic_steps_enable,oldChain=escalation_enable;
        int seconds=escalation_grace_seconds;
        try {
            escalation_enable=true;
            escalation_grace_seconds=2;
            fake_steps_enable=fake_mining_enable=herobrine_starer_enable=scary_sound_enable=mimic_steps_enable=false;
            jumpscare_enable=true;
            Jumpscares.setPool(p,"7");
            events.started(Escalation.Event.SIGN);
            int t=0;
            while(!events.awaitingScare() && t<501) { events.tick(); t++; }
            require(t>=240 && t<=500,"exactly one enabled follow-up after 12-25 seconds");
            level.setBlock(wall,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            for(int i=0;i<35;i++) events.tick();
            require(dust.isEmpty() && sounds.isEmpty() && events.awaitingScare(),"waits at wall including sound");
            level.setBlock(wall,previous,Block.UPDATE_NONE);
            for(int i=0;i<18;i++) { p.setYRot(4*i); events.tick(); }
            require(dust.isEmpty(),"rotation postponed");
            for(int i=0;i<18;i++) { p.snapTo(at.east(i%2),0,0); events.tick(); }
            require(dust.isEmpty(),"motion postponed");
            p.snapTo(at,0,0);
            // The Seam extends below foot level at zero pitch. A clear wall alone is insufficient.
            for(int i=0;i<24;i++) events.tick();
            require(events.awaitingScare() && dust.isEmpty() && sounds.isEmpty(),"floor clips lower strands");
            p.setXRot(-10);
            for(int i=0;i<6;i++) events.tick();
            require(dust.isEmpty(),"requires six steady intervals");
            events.tick();
            require(!dust.isEmpty() && sounds.size()==2 && !events.awaitingScare(),"single cue and reveal");
            for(int i=0;i<39;i++) { events.started(Escalation.Event.LONG_NIGHT); events.tick(); }
            require(!events.available(),"grace period");
            events.tick();
            require(events.available(),"grace ends without chaining the follow-up");
            jumpscare_enable=false;
            events.longNight();
            for(int i=0;i<501;i++) events.tick();
            require(!events.awaitingScare() && sounds.size()==2 && !Footsteps.busy(p),"disabled follow-ups stay off");
            System.out.println("NIGHTCHECK OK obstructed view, rotation, motion, single escalation, grace and disabled events");
        } finally {
            level.setBlock(wall,previous,Block.UPDATE_NONE);
            Jumpscares.setPool(p,"default");
            escalation_enable=oldChain;
            escalation_grace_seconds=seconds;
            fake_steps_enable=oldSteps;
            fake_mining_enable=oldMining;
            herobrine_starer_enable=oldWatcher;
            scary_sound_enable=oldSound;
            jumpscare_enable=oldJump;
            mimic_steps_enable=oldMimic;
        }
    }
}
