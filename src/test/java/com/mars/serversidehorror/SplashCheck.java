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

import static com.mars.serversidehorror.CommonClass.random;
import static com.mars.serversidehorror.ServersideHorrorConfig.*;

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
        var rng=random;
        int chance=scary_sound_chance, grace=grace_period, seconds=escalation_grace_seconds;
        boolean enabled=scary_sound_enable, chain=escalation_enable;
        try {
            random=RandomSource.create(325);
            received.clear();
            sounds.clear();
            var state=PlayerEvents.of(p);
            var events=state.events;
            scary_sound_enable=escalation_enable=true;
            scary_sound_chance=1;
            grace_period=-1;
            escalation_grace_seconds=26;
            events.tick();
            check(events.available() && dispatcher.execute("horror sound",op)==0 && sounds.isEmpty(),
                    "dry land stays silent and consumes no grace");
            level.setBlock(water,Blocks.WATER.defaultBlockState(),Block.UPDATE_NONE);
            check(!WaterSplash.play(p),"isolated irrigation hole excluded");
            level.setBlock(edge,Blocks.WATER.defaultBlockState(),Block.UPDATE_NONE);
            level.setBlock(water.above(),Blocks.ICE.defaultBlockState(),Block.UPDATE_NONE);
            level.setBlock(edge.above(),Blocks.ICE.defaultBlockState(),Block.UPDATE_NONE);
            check(!WaterSplash.play(p),"ice cover excluded");
            level.setBlock(water.above(),old.get(water.above()),Block.UPDATE_NONE);
            level.setBlock(edge.above(),old.get(edge.above()),Block.UPDATE_NONE);
            p.snapTo(at.south(4),0,0);
            check(!WaterSplash.play(p),"sources beyond ten blocks excluded");
            p.snapTo(at.north(5).east(2),0,0);
            check(!WaterSplash.play(p),"sources at the listener's feet excluded");
            p.snapTo(at,180,0);
            check(!WaterSplash.play(p),"water directly ahead excluded");
            p.snapTo(at,0,0);
            var wall=at.north(2).east(1).above();
            level.setBlock(wall,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            check(!WaterSplash.play(p),"solid wall blocks both sources");
            level.setBlock(wall,old.get(wall),Block.UPDATE_NONE);
            scary_sound_enable=false;
            events.tick();
            check(sounds.isEmpty() && events.available(),"disabled automatic roll");
            for (var command:List.of("horror sound","horror sound splash")) {
                check(dispatcher.execute(command,op)==1 && sounds.size()==1 && received.isEmpty()
                        && events.available(),"one private manual cue with rolls disabled");
                var pkt=sounds.getFirst();
                check(pkt.getSound().value()==SoundEvents.PLAYER_SPLASH && pkt.getSource()==SoundSource.AMBIENT
                        && pkt.getVolume()==0.88f && pkt.getPitch()==0.89f
                        && (pkt.getX()==water.getX()+0.5 || pkt.getX()==edge.getX()+0.5)
                        && pkt.getZ()==water.getZ()+0.5 && Math.abs(pkt.getY()-water.getY()-0.9)<0.13,
                        "preview mix at the actual surface");
                sounds.clear();
            }
            scary_sound_enable=true;
            check(Footsteps.start(p,true),"walk started for busy check");
            events.tick();
            check(events.available() && sounds.isEmpty(),"no automatic splash over another scare");
            Footsteps.stop(p);
            grace_period=10;
            events.tick();
            check(events.available() && sounds.isEmpty(),"world grace");
            grace_period=-1;
            events.tick();
            check(sounds.size()==1 && !events.available() && PlayerEvents.of(other).events.available()
                    && received.isEmpty(),"automatic splash starts only the listener break");
            PlayerEvents.of(other).events.tick();
            PlayerEvents.stop(other);
            check(received.stream().filter(ClientboundSoundPacket.class::isInstance).count()==1
                    && sounds.size()==1 && !events.available(),"second listener independent on stop");
            for (int tick=1;tick<=520;tick++) {
                events.tick();
                if (events.available()!=(tick==520)) throw new AssertionError("splash grace tick "+tick);
            }
            check(sounds.size()==1 && state.watcherCount()==0 && !events.awaitingScare()
                    && level.getBlockState(water).is(Blocks.WATER) && level.getBlockState(edge).is(Blocks.WATER),
                    "no follow-up, watcher or block edits");
        } finally {
            random=rng;
            scary_sound_chance=chance;
            scary_sound_enable=enabled;
            grace_period=grace;
            escalation_enable=chain;
            escalation_grace_seconds=seconds;
            old.forEach((pos,block)->level.setBlock(pos,block,Block.UPDATE_NONE));
            p.snapTo(at,0,0);
            PlayerEvents.stop(other);
            PlayerEvents.stop(p);
            sounds.clear();
            received.clear();
        }
    }
}
