package com.mars.serversidehorror;

import java.util.HashMap;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import static com.mars.serversidehorror.EventId.*;

public final class SplashCheck {
    private static void check(boolean ok,String label) {
        if (!ok) throw new AssertionError("splash "+label);
        System.out.println("NIGHTCHECK OK splash "+label);
    }

    public static void run(CommandSourceStack op,ServerPlayer p,ServerPlayer other,BlockPos at,
                           List<Packet<?>> received,List<ClientboundSoundPacket> sounds) throws Exception {
        var dispatcher=op.getServer().getCommands().getDispatcher();
        var level=p.level();
        var water=at.north(6).east(2).below();
        var edge=water.east();
        var old=new HashMap<BlockPos,BlockState>();
        for (var pos:List.of(water,edge,water.above(),edge.above(),at.north(2).east(1).above()))
            old.put(pos,level.getBlockState(pos));
        var rng=PlayerEvents.of(p).random;
        try (var config = new TestSettings()) {
            PlayerEvents.of(p).random=RandomSource.create(325);
            received.clear();
            sounds.clear();
            var events=EventRuntime.of(p);
            config.isolate(SPLASH).only("splash").set("events.splash.oneIn",1).set("pacing.graceSeconds",26).apply();
            events.tick();
            check(events.pacing.available() && dispatcher.execute("horror sound",op)==0 && sounds.isEmpty(),
                    "dry land stays silent and consumes no grace");
            level.setBlock(water,Blocks.WATER.defaultBlockState(),Block.UPDATE_NONE);
            check(!events.request(SPLASH,EventCause.MANUAL).accepted(),"isolated irrigation hole excluded");
            level.setBlock(edge,Blocks.WATER.defaultBlockState(),Block.UPDATE_NONE);
            level.setBlock(water.above(),Blocks.ICE.defaultBlockState(),Block.UPDATE_NONE);
            level.setBlock(edge.above(),Blocks.ICE.defaultBlockState(),Block.UPDATE_NONE);
            check(!events.request(SPLASH,EventCause.MANUAL).accepted(),"ice cover excluded");
            level.setBlock(water.above(),old.get(water.above()),Block.UPDATE_NONE);
            level.setBlock(edge.above(),old.get(edge.above()),Block.UPDATE_NONE);
            p.snapTo(at.south(4),0,0);
            check(!events.request(SPLASH,EventCause.MANUAL).accepted(),"sources beyond ten blocks excluded");
            p.snapTo(at.north(5).east(2),0,0);
            check(!events.request(SPLASH,EventCause.MANUAL).accepted(),"sources at the listener's feet excluded");
            p.snapTo(at,180,0);
            check(!events.request(SPLASH,EventCause.MANUAL).accepted(),"water directly ahead excluded");
            p.snapTo(at,0,0);
            var wall=at.north(2).east(1).above();
            level.setBlock(wall,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            check(!events.request(SPLASH,EventCause.MANUAL).accepted(),"solid wall blocks both sources");
            level.setBlock(wall,old.get(wall),Block.UPDATE_NONE);
            config.set("events.splash.natural",false).apply();
            events.tick();
            check(sounds.isEmpty() && events.pacing.available(),"disabled automatic roll");
            for (var command:List.of("horror sound","horror sound splash")) {
                check(dispatcher.execute(command,op)==1 && sounds.size()==1 && received.isEmpty()
                        && events.pacing.available(),"one private manual cue with rolls disabled");
                var pkt=sounds.getFirst();
                check(pkt.getSound().value()==SoundEvents.GENERIC_SPLASH && pkt.getSource()==SoundSource.AMBIENT
                        && pkt.getVolume()==0.88f && pkt.getPitch()==0.89f
                        && (pkt.getX()==water.getX()+0.5 || pkt.getX()==edge.getX()+0.5)
                        && pkt.getZ()==water.getZ()+0.5 && Math.abs(pkt.getY()-water.getY()-0.9)<0.13,
                        "generic splash preserves the mix at the actual surface");
                sounds.clear();
            }
            var target = "horror target " + other.getScoreboardName() + " sound splash";
            other.snapTo(at,180,0);
            check(dispatcher.execute(target,op)==0 && received.isEmpty() && sounds.isEmpty(),
                    "target facing the lake is refused even when issuer faces away");
            other.snapTo(at,0,0);
            p.snapTo(at,180,0);
            check(dispatcher.execute(target,op)==1 && received.size()==1
                    && received.getFirst() instanceof ClientboundSoundPacket cue
                    && cue.getSound().value()==SoundEvents.GENERIC_SPLASH && sounds.isEmpty(),
                    "only the target gets the splash when issuer faces the lake");
            received.clear();
            p.snapTo(at.north(4).east(2).above(2),0,0);
            check(dispatcher.execute("horror sound splash",op)==1 && sounds.size()==1 && received.isEmpty(),
                    "open water two blocks behind a raised bank is over four blocks from the ears");
            sounds.clear();
            p.snapTo(at,0,0);
            config.set("events.splash.natural",true).set("events.steps.enabled",true).apply();
            check(events.request(STEPS,EventCause.MANUAL).accepted(),"walk started for busy check");
            events.tick();
            check(events.pacing.available() && sounds.isEmpty(),"no automatic splash over another scare");
            PlayerEvents.stop(p);
            events=EventRuntime.of(p);
            config.set("graceDays",10).apply();
            events.tick();
            check(events.pacing.available() && sounds.isEmpty(),"world grace");
            config.set("graceDays",-1).apply();
            events.tick();
            check(sounds.size()==1 && !events.pacing.available() && EventRuntime.of(other).pacing.available()
                    && received.isEmpty(),"automatic splash starts only the listener break");
            EventRuntime.of(other).tick();
            PlayerEvents.stop(other);
            check(received.stream().filter(ClientboundSoundPacket.class::isInstance).count()==1
                    && sounds.size()==1 && !events.pacing.available(),"second listener independent on stop");
            for (int tick=1;tick<520;tick++) events.tick();
            check(!events.pacing.available() && sounds.size()==1 && events.graceQueue.position(SPLASH)==1,
                    "repeated personal rolls stay silent until the last grace tick");
            events.tick();
            check(sounds.size()==2 && events.graceQueue.empty() && events.pacing.graceTicks()==520
                    && TestEvents.watchers(p)==0 && !events.queued(JUMPSCARE)
                    && level.getBlockState(water).is(Blocks.WATER) && level.getBlockState(edge).is(Blocks.WATER),
                    "one independent roll delivered at grace end without watcher or edits");
            p.snapTo(at,180,0);
            for (int tick=0;tick<520;tick++) events.tick();
            check(sounds.size()==2 && events.graceQueue.position(SPLASH)==1,"visible water blocks delivery");
            p.snapTo(at,0,0);
            for (int tick=1;tick<100;tick++) events.tick();
            check(sounds.size()==2,"no splash before the retry");
            events.tick();
            check(sounds.size()==3 && events.graceQueue.empty(),"suitable on the next five-second check");
        } finally {
            if (PlayerEvents.find(p) != null) PlayerEvents.find(p).random = rng;
            old.forEach((pos,block)->level.setBlock(pos,block,Block.UPDATE_NONE));
            p.snapTo(at,0,0);
            PlayerEvents.stop(other);
            PlayerEvents.stop(p);
            sounds.clear();
            received.clear();
        }
    }
}
