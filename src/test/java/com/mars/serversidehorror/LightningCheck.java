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

import static com.mars.serversidehorror.EventId.*;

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
    static void settleLight(ServerPlayer player) throws InterruptedException {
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
        var oldRandom = PlayerEvents.of(target).random;
        float hp = target.getHealth(), otherHp = other.getHealth();
        var copper = Blocks.COPPER_BLOCK.weathering().oxidized().defaultBlockState();
        var rod = Blocks.LIGHTNING_ROD.weathering().unaffected().defaultBlockState();
        TestSettings.operator(target, true);
        players.add(target);
        players.add(other);
        try (var config = new TestSettings()) {
            PlayerEvents.of(target).random = RandomSource.create(107);
            target.snapTo(at.getX()+0.21,at.getY(),at.getZ()+0.84,0,0);
            other.snapTo(at,0,0);
            other.setChunkTrackingView(ChunkTrackingView.of(target.chunkPosition(),4));
            level.setBlock(roof,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            settleLight(target);
            verify(dispatcher.execute("horror lightning",command)==0 && !EventRuntime.of(target).queued(LIGHTNING)
                    && bolts(own).isEmpty() && seen.isEmpty(),"indoor manual request fails without queuing");
            verify(dispatcher.execute("hitPlayerLightning @s",command)==1 && EventRuntime.of(target).queued(LIGHTNING)
                    && !EventRuntime.of(other).queued(LIGHTNING) && bolts(own).isEmpty(),"operator queues only the target");
            PlayerEvents.stop(target);
            verify(!EventRuntime.of(target).queued(LIGHTNING),"stop cancels the queued strike");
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
                    && own.equals(List.of(bolt)) && EventRuntime.of(target).pacing.available()
                    && TestEvents.watchers(target)==0 && TestEvents.watchers(other)==0,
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
            config.only().set("events.lightning.tuning.share",false).set("events.lightning.tuning.lifetimeTicks",1).apply();
            verify(dispatcher.execute("horror lightning",command)==1 && bolts(own).size()==1 && seen.isEmpty(),
                    "sharing off excludes a nearby tracking viewer");
            PlayerEvents.tick();
            verify(removed(own,bolts(own).getFirst().getId()) && seen.isEmpty(),"configured one-tick lifetime");
            own.clear();
            other.snapTo(at.east(4),0,0);
            config.set("events.lightning.tuning.share",true).set("events.lightning.tuning.maxViewerDistance",2).apply();
            verify(dispatcher.execute("horror lightning",command)==1 && bolts(own).size()==1 && seen.isEmpty(),
                    "distance cap excludes tracked viewer");
            PlayerEvents.tick();
            own.clear();
            other.snapTo(at,0,0);
            config.set("events.lightning.tuning.maxViewerDistance",0).set("events.lightning.tuning.lifetimeTicks",40).apply();
            other.setChunkTrackingView(ChunkTrackingView.EMPTY);
            level.setBlock(floor,rod,Block.UPDATE_NONE);
            level.setBlock(roof,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            settleLight(target);
            config.only("lightning").set("events.lightning.oneIn",1)
                    .set("events.lightning.cooldownSeconds",60).set("pacing.graceSeconds",26).apply();
            var state = EventRuntime.of(target);
            state.tick();
            PlayerEvents.tick();
            verify(state.queued(LIGHTNING) && state.pacing.available() && bolts(own).isEmpty(),"pending under cover");
            level.setBlock(roof,oldRoof,Block.UPDATE_NONE);
            settleLight(target);
            PlayerEvents.tick();
            verify(!state.queued(LIGHTNING) && !state.pacing.available() && EventRuntime.of(other).pacing.available()
                    && bolts(own).size()==1 && bolts(own).getFirst().getId()!=bolt.getId()
                    && level.getEntities(EntityTypes.LIGHTNING_BOLT, b -> true).isEmpty() && seen.isEmpty()
                    && level.getBlockState(floor)==rod && TestEvents.watchers(target)==0,
                    "open sky starts only the target break, untracked viewer excluded, rod unchanged");
            // The cooldown suppresses subsequent rolls throughout this strike's grace window.
            for (int tick=1;tick<=520;tick++) {
                state.tick();
                PlayerEvents.tick();
                if (state.pacing.available() != (tick==520))
                    throw new AssertionError("Incorrect lightning grace at tick "+tick);
            }
            verify(own.size()==2 && removed(own,bolts(own).getFirst().getId()) && seen.isEmpty()
                    && !state.queued(JUMPSCARE) && TestEvents.watchers(target)==0,
                    "automatic strike ends without a watcher or follow-up");
            own.clear();
            verify(dispatcher.execute("hitPlayerLightning @s",command)==1,"operator strike queued outdoors");
            own.clear();
            PlayerEvents.tick();
            verify(own.size()==1 && bolts(own).size()==1 && !state.queued(LIGHTNING) && TestEvents.watchers(target)==0,
                    "operator strike sends only the bolt");
        } finally {
            if (PlayerEvents.find(target) != null) PlayerEvents.find(target).random = oldRandom;
            WatcherCheck.trunks(target,at,false);
            level.setBlock(roof,oldRoof,Block.UPDATE_NONE);
            level.setBlock(floor,oldFloor,Block.UPDATE_NONE);
            PlayerEvents.stop(target);
            PlayerEvents.stop(other);
            players.remove(target);
            TestSettings.operator(target, false);
            players.remove(other);
        }
    }
}
