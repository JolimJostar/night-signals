package com.mars.serversidehorror;

import java.util.List;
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

    private static void mimic(ServerPlayer p,BlockPos at,List<ClientboundSoundPacket> sounds) {
        sounds.clear();
        var echo=PlayerEvents.of(p).mimic;
        var starts=new java.util.HashSet<Integer>();
        var stops=new java.util.HashSet<Integer>();
        var durations=new java.util.HashSet<Integer>();
        for (int trial=0;trial<64;trial++) {
            sounds.clear();
            require(echo.start() && !echo.start(),"one mimic sequence");
            for(int t=0;t<20;t++) echo.tick();
            require(sounds.isEmpty(),"no footsteps while idle");
            int elapsed=20;
            for(int walk=0;walk<2;walk++) {
                sounds.clear();
                int lag=0;
                // Walk out and back within the same encounter. Strides land on ticks 7, 14, 20, 27.
                for(int i=1;i<=27;i++) {
                    double z=at.getZ()+0.5+(walk==0 ? i : 27-i)*0.25;
                    p.snapTo(at.getX()+0.5,at.getY(),z,0,0);
                    p.setOnGround(true);
                    echo.tick();
                    elapsed++;
                    if (lag==0 && !sounds.isEmpty()) {
                        lag=i-7;
                        require(lag>=4 && lag<=12,"start delay");
                        starts.add(lag);
                        require(walk==0 ? sounds.getFirst().getZ()<z : sounds.getFirst().getZ()>z,
                                "echo behind direction of movement");
                    }
                    if (lag!=0) {
                        int expected=1+(i>=14+lag ? 1 : 0)+(i>=20+lag ? 1 : 0);
                        require(sounds.size()==expected,"steady lag while moving");
                    }
                }
                require(lag!=0,"audible walk");
                sounds.clear();
                int finalStep=0;
                for (int i=1;i<=20;i++) {
                    echo.tick();
                    elapsed++;
                    if (finalStep==0 && !sounds.isEmpty()) finalStep=i;
                }
                require(sounds.size()==1 && finalStep>=4 && finalStep<=10,"one delayed final step");
                stops.add(finalStep);
            }
            sounds.clear();
            while (echo.active() && elapsed<=1200) { echo.tick(); elapsed++; }
            require(!echo.active() && elapsed>=900 && elapsed<=1200,"45 to 60 seconds");
            durations.add(elapsed);
            require(sounds.isEmpty() && !Footsteps.busy(p),"no sound while idle or sprint ending");
        }
        require(starts.size()==9 && stops.size()==7 && durations.size()>1,"randomized mimic timings");
        require(echo.start(),"new mimic after timeout");
        p.snapTo(at.south(2),0,0);
        p.setOnGround(true);
        echo.tick();
        p.snapTo(at.north(4),0,0);
        echo.tick();
        for(int i=0;i<20;i++) echo.tick();
        require(!echo.active() && sounds.isEmpty(),"teleport clears pending steps");
        PlayerEvents.stop(p);
        p.snapTo(at,0,0);
        System.out.println("NIGHTCHECK OK 64 mimics, 128 walks, 45-60s, all start/stop delays, cadence and cancellation");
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
