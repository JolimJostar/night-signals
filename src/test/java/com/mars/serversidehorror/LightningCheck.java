package com.mars.serversidehorror;

import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import static com.mars.serversidehorror.CommonClass.random;
import static com.mars.serversidehorror.ServersideHorrorConfig.*;

public final class LightningCheck {
    private static void verify(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        System.out.println("NIGHTCHECK OK lightning " + label);
    }

    private static ServerPlayer player(ServerLevel level, String name, List<Packet<?>> packets) {
        var profile = new GameProfile(UUID.randomUUID(), name);
        var server = level.getServer();
        var player = new ServerPlayer(server, level, profile, ClientInformation.createDefault());
        new ServerGamePacketListenerImpl(server, new Connection(PacketFlow.SERVERBOUND), player,
                CommonListenerCookie.createInitial(profile, false)) {
            @Override public void send(Packet<?> packet) { packets.add(packet); }
        };
        return player;
    }

    private static List<ClientboundAddEntityPacket> bolts(List<Packet<?>> packets) {
        return packets.stream().filter(ClientboundAddEntityPacket.class::isInstance)
                .map(ClientboundAddEntityPacket.class::cast)
                .filter(packet -> packet.getType() == EntityTypes.LIGHTNING_BOLT).toList();
    }

    private static boolean removed(List<Packet<?>> packets, int id) {
        return packets.stream().anyMatch(packet -> packet instanceof ClientboundRemoveEntitiesPacket r
                && r.entityIds().contains(id));
    }

    // canSeeSky reads the asynchronous light engine. Wait only in the test.
    private static void settleLight(ServerPlayer player) throws InterruptedException {
        var light = player.level().getChunkSource().getLightEngine();
        var chunk = player.chunkPosition();
        var ready = light.waitForPendingTasks(chunk.x(),chunk.z());
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (!ready.isDone()) {
            if (System.nanoTime() > deadline) throw new AssertionError("lighting timeout");
            light.tryScheduleUpdate();
            Thread.sleep(1);
        }
        ready.join();
    }

    public static void run(CommandSourceStack op, BlockPos at) throws Exception {
        var level = op.getLevel();
        var players = op.getServer().getPlayerList().getPlayers();
        var dispatcher = op.getServer().getCommands().getDispatcher();
        var own = new ArrayList<Packet<?>>();
        var seen = new ArrayList<Packet<?>>();
        var target = player(level,"StrikeTarget",own);
        var other = player(level,"StrikeWitness",seen);
        var command = op.withEntity(target);
        var floor = at.below();
        var roof = at.above(3);
        var oldFloor = level.getBlockState(floor);
        var oldRoof = level.getBlockState(roof);
        var oldRandom = random;
        int oldChance = random_lightning_chance, oldGrace = grace_period;
        int oldBreak = escalation_grace_seconds;
        boolean oldEnabled = random_lightning_enable, oldChain = escalation_enable;
        float hp = target.getHealth(), otherHp = other.getHealth();
        var copper = Blocks.COPPER_BLOCK.weathering().oxidized().defaultBlockState();
        var rod = Blocks.LIGHTNING_ROD.weathering().unaffected().defaultBlockState();
        players.add(target);
        players.add(other);
        try {
            random = RandomSource.create(107);
            target.snapTo(at.getX()+0.21,at.getY(),at.getZ()+0.84,0,0);
            other.snapTo(at,0,0);
            other.setChunkTrackingView(ChunkTrackingView.of(target.chunkPosition(),4));
            level.setBlock(roof,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            settleLight(target);
            verify(dispatcher.execute("horror lightning",command)==0 && !PlayerEvents.of(target).lightning
                    && bolts(own).isEmpty() && seen.isEmpty(),"indoor manual request fails without queuing");
            verify(dispatcher.execute("hitPlayerLightning @s",command)==1 && PlayerEvents.of(target).lightning
                    && !PlayerEvents.of(other).lightning && bolts(own).isEmpty(),"operator queues only the target");
            PlayerEvents.stop(target);
            verify(!PlayerEvents.of(target).lightning,"stop cancels the queued strike");
            level.setBlock(roof,oldRoof,Block.UPDATE_NONE);
            settleLight(target);
            level.setBlock(floor,copper,Block.UPDATE_NONE);
            WatcherCheck.trunks(target,at,true);
            own.clear();
            verify(dispatcher.execute("horror lightning",command)==1 && bolts(own).size()==1,
                    "one manual strike outdoors");
            var bolt = bolts(own).getFirst();
            verify(bolt.getX()==target.getX() && bolt.getY()==target.getY() && bolt.getZ()==target.getZ()
                    && level.getEntity(bolt.getId())==null && seen.equals(List.of(bolt))
                    && own.equals(List.of(bolt)) && PlayerEvents.of(target).events.available()
                    && PlayerEvents.of(target).watcherCount()==0 && PlayerEvents.of(other).watcherCount()==0,
                    "only the shared bolt at exact coordinates, no watcher even with cover");
            PlayerEvents.stop(target);
            verify(removed(own,bolt.getId()) && seen.size()==1,"independent cleanup on stop");
            for (int i=0;i<40;i++) PlayerEvents.tick();
            verify(seen.size()==2 && removed(seen,bolt.getId()) && level.getBlockState(floor)==copper
                    && level.isEmptyBlock(at) && target.getHealth()==hp && other.getHealth()==otherHp,
                    "observer cleanup, unchanged copper, air and health");
            seen.clear();
            own.clear();
            // Two commands can overlap. The first removal must leave the newer bolt alone.
            dispatcher.execute("horror lightning", command);
            PlayerEvents.tick();
            dispatcher.execute("horror lightning", command);
            var pair = bolts(own);
            verify(pair.size()==2 && pair.equals(bolts(seen)) && pair.getFirst().getId()!=pair.getLast().getId(),
                    "overlapping strikes have independent IDs");
            for (int i=0;i<39;i++) PlayerEvents.tick();
            verify(removed(own,pair.getFirst().getId()) && !removed(own,pair.getLast().getId())
                    && removed(seen,pair.getFirst().getId()) && !removed(seen,pair.getLast().getId()),
                    "first removal preserves the second strike");
            PlayerEvents.tick();
            verify(removed(own,pair.getLast().getId()) && removed(seen,pair.getLast().getId()),
                    "last strike cleaned up for both viewers");
            seen.clear();
            own.clear();
            other.setChunkTrackingView(ChunkTrackingView.EMPTY);
            level.setBlock(floor,rod,Block.UPDATE_NONE);
            level.setBlock(roof,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            settleLight(target);
            grace_period = -1;
            escalation_enable = random_lightning_enable = true;
            random_lightning_chance = 1;
            escalation_grace_seconds = 26;
            var state = PlayerEvents.of(target);
            state.events.tick();
            state.events.tick();
            verify(state.lightning && state.events.available() && bolts(own).isEmpty(),"pending under cover");
            level.setBlock(roof,oldRoof,Block.UPDATE_NONE);
            settleLight(target);
            state.events.tick();
            verify(!state.lightning && !state.events.available() && PlayerEvents.of(other).events.available()
                    && bolts(own).size()==1 && bolts(own).getFirst().getId()!=bolt.getId()
                    && level.getEntities(EntityTypes.LIGHTNING_BOLT, b -> true).isEmpty() && seen.isEmpty()
                    && level.getBlockState(floor)==rod && state.watcherCount()==0,
                    "open sky starts only the target break, untracked viewer excluded, rod unchanged");
            // Go beyond the maximum 500-tick follow-up delay, but stop before new rolls.
            for (int tick=1;tick<=520;tick++) {
                state.events.tick();
                PlayerEvents.tick();
                if (state.events.available() != (tick==520))
                    throw new AssertionError("Incorrect lightning grace at tick "+tick);
            }
            verify(own.size()==2 && removed(own,bolts(own).getFirst().getId()) && seen.isEmpty()
                    && !state.events.awaitingScare() && state.watcherCount()==0,
                    "automatic strike ends without a watcher or follow-up");
            own.clear();
            verify(dispatcher.execute("hitPlayerLightning @s",command)==1,"operator strike queued outdoors");
            own.clear();
            state.events.tick();
            verify(own.size()==1 && bolts(own).size()==1 && !state.lightning && state.watcherCount()==0,
                    "operator strike sends only the bolt");
        } finally {
            random = oldRandom;
            random_lightning_chance = oldChance;
            grace_period = oldGrace;
            random_lightning_enable = oldEnabled;
            escalation_enable = oldChain;
            escalation_grace_seconds = oldBreak;
            WatcherCheck.trunks(target,at,false);
            level.setBlock(roof,oldRoof,Block.UPDATE_NONE);
            level.setBlock(floor,oldFloor,Block.UPDATE_NONE);
            PlayerEvents.stop(target);
            PlayerEvents.stop(other);
            players.remove(target);
            players.remove(other);
        }
    }
}
