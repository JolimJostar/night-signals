package com.mars.serversidehorror;

import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.storage.SerializableChunkData;

import static com.mars.serversidehorror.EventId.*;

public final class HauntingCheck {
    private static void check(boolean ok,String why) {
        if (!ok) throw new AssertionError(why);
    }

    private static BlockState top(BlockState state) {
        return state.setValue(DoorBlock.HALF,DoubleBlockHalf.UPPER);
    }

    private static void unload(ServerLevel world, TestSettings config) {
        // Isolate the unload callback from the test world's real ticket manager.
        var chunk=new LevelChunk(world,new ChunkPos(7,7));
        var lower=new BlockPos(119,79,119);
        var oak=Blocks.OAK_DOOR.defaultBlockState();
        var iron=Blocks.IRON_DOOR.defaultBlockState();
        for (var state : List.of(oak,iron,oak.setValue(DoorBlock.POWERED,true))) {
            var p=state==oak ? lower : state==iron ? lower.east() : lower.west();
            chunk.setBlockState(p,state,Block.UPDATE_NONE);
            chunk.setBlockState(p.above(),top(state),Block.UPDATE_NONE);
        }
        chunk.setLoaded(true);
        config.set("events.door_unload.oneIn",0).apply();
        chunk.setLoaded(false);
        check(chunk.getBlockState(lower)==oak,"disabled unload");
        chunk.setLoaded(true);
        config.set("events.door_unload.oneIn",1).apply();
        chunk.tryMarkSaved();
        chunk.setLoaded(false);
        check(chunk.isUnsaved(),"a previously clean chunk will save the open door");
        var open=oak.setValue(DoorBlock.OPEN,true);
        check(chunk.getBlockState(lower)==open && chunk.getBlockState(lower.above())==top(open)
                && chunk.getBlockState(lower.east())==iron
                && !chunk.getBlockState(lower.west()).getValue(DoorBlock.OPEN),"only hand-operated idle door opens");
        var saved=SerializableChunkData.copyOf(world,chunk);
        for (var pos : List.of(lower,lower.above())) {
            var section=saved.sectionData().stream().filter(s->s.y()==(pos.getY()>>4)).findFirst().orElseThrow();
            check(section.chunkSection().getBlockState(pos.getX()&15,pos.getY()&15,pos.getZ()&15)
                    ==chunk.getBlockState(pos),"both halves in save snapshot across section boundary");
        }
        chunk.setBlockState(lower, oak, Block.UPDATE_NONE);
        chunk.setBlockState(lower.above(), top(oak), Block.UPDATE_NONE);
        check(!DoorAccess.open(chunk, lower, oak, (pos, state) -> {
            if (pos.equals(lower)) chunk.setBlockState(pos, state, Block.UPDATE_SKIP_ALL_SIDEEFFECTS);
        }) && DoorAccess.intact(chunk, lower, oak), "refused upper write leaves no split door");
        var replacement = Blocks.BOOKSHELF.defaultBlockState();
        check(!DoorAccess.open(chunk, lower, oak, (pos, state) -> {
            chunk.setBlockState(pos, state, Block.UPDATE_SKIP_ALL_SIDEEFFECTS);
            if (pos.equals(lower)) chunk.setBlockState(pos.above(), replacement, Block.UPDATE_SKIP_ALL_SIDEEFFECTS);
        }) && chunk.getBlockState(lower.above()) == replacement, "never overwrite a concurrent replacement");
        System.out.println("NIGHTCHECK OK haunted door saved across sections, protected replacement and refused write");
    }

    private static long lids(List<Packet<?>> packets,int count) {
        return packets.stream().filter(p->p instanceof ClientboundBlockEventPacket lid
                && lid.getBlock()==Blocks.CHEST && lid.getB0()==ChestBlock.EVENT_SET_OPEN_COUNT
                && lid.getB1()==count).count();
    }

    public static void run(CommandSourceStack op, ServerPlayer viewer, ServerPlayer other, BlockPos at,
                           List<Packet<?>> packets,List<ClientboundSoundPacket> adjacent) throws Exception {
        var rng=PlayerEvents.of(viewer).random;
        var level=viewer.level();
        var d=at.south(3);
        var c=at.north(3);
        var old=List.of(d,d.above(),c,c.east(),c.above()).stream().map(level::getBlockState).toList();
        var dispatcher=op.getServer().getCommands().getDispatcher();
        var command=op.withEntity(viewer);
        try (var config = new TestSettings()) {
            PlayerEvents.of(viewer).random=RandomSource.create(994);
            config.isolate(DOOR_UNLOAD).only("door_reopen","door_unload","chest").set("events.door_reopen.oneIn",1)
                    .set("events.chest.oneIn",1).apply();
            PlayerEvents.stop(viewer);
            PlayerEvents.stop(other);
            unload(level,config);
            config.isolate(DOOR_REOPEN).apply();
            viewer.snapTo(at,0,0);
            other.snapTo(at,0,0);
            var oak=Blocks.OAK_DOOR.defaultBlockState();
            var open=oak.setValue(DoorBlock.OPEN,true);
            var block=(DoorBlock)oak.getBlock();
            level.setBlock(d,open,Block.UPDATE_NONE);
            level.setBlock(d.above(),top(open),Block.UPDATE_NONE);
            var session=PlayerEvents.of(viewer);
            block.setOpen(viewer,level,top(open),d.above(),false);
            for(int t=0;t<239;t++) HauntedDoor.KEY.of(viewer).tick();
            check(level.getBlockState(d)==oak,"no immediate reversal");
            viewer.snapTo(d.north(25),0,0);
            HauntedDoor.KEY.of(viewer).tick();
            viewer.snapTo(at,0,0);
            for(int t=0;t<801;t++) HauntedDoor.KEY.of(viewer).tick();
            check(level.getBlockState(d)==oak,"leaving earshot cancels even after return");
            block.setOpen(null,level,oak,d,true);
            block.setOpen(viewer,level,top(open),d.above(),false);
            viewer.snapTo(d.north(24),0,0);
            packets.clear();
            for(int t=0;t<801;t++) HauntedDoor.KEY.of(viewer).tick();
            check(packets.stream().filter(q->q instanceof ClientboundSoundPacket s
                    && s.getSound().value()==block.type().doorOpen() && s.getVolume()>1).count()==1,
                    "audible door at the 24-block boundary");
            check(level.getBlockState(d)==open && level.getBlockState(d.above())==top(open)
                    && !session.runtime.pacing.available(),"upper click reopens both halves and gives personal grace");
            block.setOpen(null,level,open,d,false);
            viewer.snapTo(d.north(25),0,0);
            check(!session.runtime.request(DOOR_REOPEN,EventCause.MANUAL,run -> HauntedDoor.remember(run,d)).accepted(),"reject manual outside 24");
            viewer.snapTo(d.north(24),0,0);
            check(dispatcher.execute("horror reopen",command)==1,"aim at upper half from 24 blocks");
            var sensor = d.east().above();
            var saved = level.getBlockState(sensor);
            try {
                level.setBlock(sensor, Blocks.OBSERVER.defaultBlockState().setValue(
                        net.minecraft.world.level.block.ObserverBlock.FACING, net.minecraft.core.Direction.WEST),
                        Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_ALL_SIDEEFFECTS);
                for(int t=0;t<40;t++) HauntedDoor.KEY.of(viewer).tick();
                check(level.getBlockState(d)==open && level.getBlockState(d.above())==top(open)
                        && !level.getBlockTicks().hasScheduledTick(sensor, Blocks.OBSERVER),
                        "open the same door without pulsing an adjacent observer");
            } finally {
                level.setBlock(sensor, saved, Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_ALL_SIDEEFFECTS);
            }
            block.setOpen(null,level,open,d,false);
            viewer.snapTo(at,0,0);
            packets.clear();
            check(session.runtime.request(DOOR_REOPEN,EventCause.MANUAL,run -> HauntedDoor.remember(run,d)).accepted(),"near door");
            for(int t=0;t<40;t++) HauntedDoor.KEY.of(viewer).tick();
            check(packets.stream().filter(q->q instanceof ClientboundSoundPacket s
                    && s.getSound().value()==block.type().doorOpen()).count()==1,"no duplicate nearby door sound");
            block.setOpen(null,level,open,d,false);
            check(session.runtime.request(DOOR_REOPEN,EventCause.MANUAL,run -> HauntedDoor.remember(run,d)).accepted(),"arm edit test");
            block.setOpen(null,level,oak,d,true);
            block.setOpen(null,level,open,d,false);
            for(int t=0;t<50;t++) HauntedDoor.KEY.of(viewer).tick();
            check(level.getBlockState(d)==oak,"other use cancels stale timer even if closed again");
            check(session.runtime.request(DOOR_REOPEN,EventCause.MANUAL,run -> HauntedDoor.remember(run,d)).accepted(),"arm stop test");
            PlayerEvents.stop(viewer);
            for(int t=0;t<50;t++) PlayerEvents.tick();
            check(level.getBlockState(d)==oak,"stop cancels pending real opening");
            System.out.println("NIGHTCHECK OK real door close, earshot, grace, command and stop");
            System.out.println("NIGHTCHECK OK exact 24-block door, single near and far sound, cancelled at 25");
            check(dispatcher.getRoot().getChild("horror").getChild("window")==null,"window command removed");
            config.isolate(CHEST).apply();
            var box=Blocks.CHEST.defaultBlockState();
            level.setBlock(c,box,Block.UPDATE_NONE);
            session=PlayerEvents.of(viewer);
            viewer.snapTo(at,180,0);
            check(dispatcher.execute("horror chest",command)==0,"reject visible chest");
            viewer.snapTo(at,0,0);
            level.setBlock(c.above(),Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            check(!session.runtime.request(CHEST,EventCause.MANUAL).accepted(),"reject blocked lid");
            level.setBlock(c.above(),Blocks.AIR.defaultBlockState(),Block.UPDATE_NONE);
            packets.clear();
            adjacent.clear();
            check(session.runtime.request(CHEST,EventCause.NATURAL).accepted(),"arm chest range test");
            viewer.snapTo(at.south(8),0,0);
            ChestLid.KEY.of(viewer).tick();
            viewer.snapTo(at,0,0);
            for(int t=0;t<100;t++) ChestLid.KEY.of(viewer).tick();
            check(lids(packets,1)==0,"leaving and returning cancels the chest");
            check(session.runtime.request(CHEST,EventCause.NATURAL).accepted(),"schedule private lid");
            for(int t=0;t<99;t++) ChestLid.KEY.of(viewer).tick();
            check(lids(packets,1)==0,"require dwell");
            viewer.snapTo(at,180,0);
            ChestLid.KEY.of(viewer).tick();
            check(lids(packets,1)==0,"turning around before opening cancels");
            viewer.snapTo(at,0,0);
            session.runtime.tick();
            for(int t=0;t<100;t++) ChestLid.KEY.of(viewer).tick();
            check(lids(packets,1)==1 && ChestLid.KEY.of(viewer).active() && !session.runtime.pacing.available(),"natural lid and grace");
            viewer.snapTo(at,180,0);
            for(int t=0;t<29;t++) ChestLid.KEY.of(viewer).tick();
            check(lids(packets,0)==0,"turning can catch the open lid");
            ChestLid.KEY.of(viewer).tick();
            check(lids(packets,0)==1 && packets.stream().filter(ClientboundSoundPacket.class::isInstance).count()==2
                    && adjacent.isEmpty() && ChestBlockEntity.getOpenCount(level,c)==0,"private lid and sound pair");
            viewer.snapTo(at,0,0);
            for (boolean openingCue : List.of(false, true)) {
                packets.clear();
                config.set("events.chest.tuning.openSound", openingCue).set("events.chest.tuning.closeSound", !openingCue)
                        .set("events.chest.tuning.openTicks", 1).apply();
                check(dispatcher.execute("horror chest",command)==1 && lids(packets,1)==1, "custom lid");
                check(packets.stream().filter(ClientboundSoundPacket.class::isInstance).count()==(openingCue?1:0),
                        "opening layer");
                ChestLid.KEY.of(viewer).tick();
                check(lids(packets,0)==1 && packets.stream().filter(ClientboundSoundPacket.class::isInstance).count()==1,
                        "independent closing layer");
            }
            level.setBlock(c,box.setValue(ChestBlock.TYPE,ChestType.LEFT),Block.UPDATE_NONE);
            level.setBlock(c.east(),box.setValue(ChestBlock.TYPE,ChestType.RIGHT),Block.UPDATE_NONE);
            packets.clear();
            check(dispatcher.execute("horror chest",command)==1 && lids(packets,1)==2,"open both halves");
            check(EventRuntime.of(other).request(CHEST,EventCause.MANUAL).accepted(),"independent second chest");
            PlayerEvents.stop(viewer);
            check(lids(packets,0)==2 && ChestLid.KEY.of(other).active(),"clear only this viewer's double chest");
            System.out.println("NIGHTCHECK OK private chests, occlusion, dwell, double lids and independent stop");
        } finally {
            PlayerEvents.stop(viewer);
            PlayerEvents.stop(other);
            int i=0;
            for (var pos : List.of(d,d.above(),c,c.east(),c.above())) level.setBlock(pos,old.get(i++),Block.UPDATE_NONE);
            if (PlayerEvents.find(viewer) != null) PlayerEvents.find(viewer).random = rng;
            viewer.snapTo(at,0,0);
            other.snapTo(at,0,0);
            packets.clear();
            adjacent.clear();
        }
    }
}
