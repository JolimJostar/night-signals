package com.mars.serversidehorror;

import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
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

import static com.mars.serversidehorror.ServersideHorrorConfig.*;

public final class HauntingCheck {
    private static void check(boolean ok,String why) {
        if (!ok) throw new AssertionError(why);
    }

    private static BlockState top(BlockState state) {
        return state.setValue(DoorBlock.HALF,DoubleBlockHalf.UPPER);
    }

    private static void unload(ServerLevel world) {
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
        door_unload_chance=0;
        chunk.setLoaded(false);
        check(chunk.getBlockState(lower)==oak,"disabled unload");
        chunk.setLoaded(true);
        door_unload_chance=1;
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
        System.out.println("NIGHTCHECK OK haunted door saved on real loaded-to-unloaded transition");
    }

    private static long lids(List<Packet<?>> packets,int count) {
        return packets.stream().filter(p->p instanceof ClientboundBlockEventPacket lid
                && lid.getBlock()==Blocks.CHEST && lid.getB0()==ChestBlock.EVENT_SET_OPEN_COUNT
                && lid.getB1()==count).count();
    }

    public static void run(CommandSourceStack op, ServerPlayer viewer, ServerPlayer other, BlockPos at,
                           List<Packet<?>> packets,List<ClientboundSoundPacket> adjacent) throws Exception {
        int grace=grace_period, away=door_unload_chance, near=door_reopen_chance, odds=haunted_chest_chance;
        boolean doors=haunted_doors_enable, chests=haunted_chests_enable, sequence=escalation_enable;
        var rng=CommonClass.random;
        var level=viewer.level();
        var d=at.south(3);
        var c=at.north(3);
        var old=List.of(d,d.above(),c,c.east(),c.above()).stream().map(level::getBlockState).toList();
        var dispatcher=op.getServer().getCommands().getDispatcher();
        var command=op.withEntity(viewer);
        try {
            CommonClass.random=RandomSource.create(994);
            grace_period=-1;
            haunted_doors_enable=haunted_chests_enable=escalation_enable=true;
            door_reopen_chance=haunted_chest_chance=1;
            PlayerEvents.stop(viewer);
            PlayerEvents.stop(other);
            unload(level);
            viewer.snapTo(at,0,0);
            other.snapTo(at,0,0);
            var oak=Blocks.OAK_DOOR.defaultBlockState();
            var open=oak.setValue(DoorBlock.OPEN,true);
            var block=(DoorBlock)oak.getBlock();
            level.setBlock(d,open,Block.UPDATE_NONE);
            level.setBlock(d.above(),top(open),Block.UPDATE_NONE);
            var session=PlayerEvents.of(viewer);
            block.setOpen(viewer,level,top(open),d.above(),false);
            for(int t=0;t<239;t++) session.haunts.tick();
            check(level.getBlockState(d)==oak,"no immediate reversal");
            viewer.snapTo(d.north(25),0,0);
            session.haunts.tick();
            viewer.snapTo(at,0,0);
            for(int t=0;t<801;t++) session.haunts.tick();
            check(level.getBlockState(d)==oak,"leaving earshot cancels even after return");
            block.setOpen(null,level,oak,d,true);
            block.setOpen(viewer,level,top(open),d.above(),false);
            viewer.snapTo(d.north(24),0,0);
            packets.clear();
            for(int t=0;t<801;t++) session.haunts.tick();
            check(packets.stream().filter(q->q instanceof ClientboundSoundPacket s
                    && s.getSound().value()==block.type().doorOpen() && s.getVolume()>1).count()==1,
                    "audible door at the 24-block boundary");
            check(level.getBlockState(d)==open && level.getBlockState(d.above())==top(open)
                    && !session.events.available(),"upper click reopens both halves and gives personal grace");
            block.setOpen(null,level,open,d,false);
            viewer.snapTo(d.north(25),0,0);
            check(!session.haunts.remember(d,true),"reject manual outside 24");
            viewer.snapTo(d.north(24),0,0);
            check(dispatcher.execute("horror reopen",command)==1,"aim at upper half from 24 blocks");
            for(int t=0;t<40;t++) session.haunts.tick();
            check(level.getBlockState(d)==open,"door command actually opens");
            block.setOpen(null,level,open,d,false);
            viewer.snapTo(at,0,0);
            packets.clear();
            check(session.haunts.remember(d,true),"near door");
            for(int t=0;t<40;t++) session.haunts.tick();
            check(packets.stream().filter(q->q instanceof ClientboundSoundPacket s
                    && s.getSound().value()==block.type().doorOpen()).count()==1,"no duplicate nearby door sound");
            block.setOpen(null,level,open,d,false);
            check(session.haunts.remember(d,true),"arm edit test");
            block.setOpen(null,level,oak,d,true);
            block.setOpen(null,level,open,d,false);
            for(int t=0;t<50;t++) session.haunts.tick();
            check(level.getBlockState(d)==oak,"other use cancels stale timer even if closed again");
            check(session.haunts.remember(d,true),"arm stop test");
            PlayerEvents.stop(viewer);
            for(int t=0;t<50;t++) PlayerEvents.tick();
            check(level.getBlockState(d)==oak,"stop cancels pending real opening");
            System.out.println("NIGHTCHECK OK real door close, earshot, grace, command and stop");
            System.out.println("NIGHTCHECK OK exact 24-block door, single near and far sound, cancelled at 25");
            check(dispatcher.execute("horror window",command)==0,"no mining overlay on doors");
            level.setBlock(d.above(),Blocks.GLASS_PANE.defaultBlockState(),Block.UPDATE_NONE);
            level.setBlock(d,Blocks.GLASS.defaultBlockState(),Block.UPDATE_NONE);
            packets.clear();
            adjacent.clear();
            session=PlayerEvents.of(viewer);
            check(dispatcher.execute("horror window",command)==1,"glass pane command");
            for(int t=0;t<80;t++) session.haunts.tick();
            var progress=packets.stream().filter(ClientboundBlockDestructionPacket.class::isInstance)
                    .map(ClientboundBlockDestructionPacket.class::cast).toList();
            check(progress.size()==11 && progress.getLast().getProgress()==-1,"clear once after last stage");
            for(int i=0;i<10;i++) check(progress.get(i).getProgress()==i
                    && progress.get(i).getPos().equals(d.above()) && progress.get(i).getId()<0,"native crack stages");
            check(packets.stream().noneMatch(ClientboundLevelParticlesPacket.class::isInstance)
                    && packets.stream().filter(ClientboundSoundPacket.class::isInstance).count()==7
                    && adjacent.isEmpty() && level.getBlockState(d.above()).is(Blocks.GLASS_PANE),
                    "private glass sounds, no particles, pane intact");
            check(session.haunts.window.start(d),"full glass");
            session.haunts.tick();
            level.setBlock(d,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            session.haunts.tick();
            check(!session.haunts.window.active() && packets.getLast() instanceof ClientboundBlockDestructionPacket reset
                    && reset.getProgress()==-1 && level.getBlockState(d).is(Blocks.STONE),"replacement wins");
            check(dispatcher.execute("horror window",command)==1,"second preview");
            session.haunts.tick();
            PlayerEvents.stop(viewer);
            check(packets.getLast() instanceof ClientboundBlockDestructionPacket end && end.getProgress()==-1,
                    "stop clears outstanding window cracks");
            System.out.println("NIGHTCHECK OK window native 10 stages, no particles, replacement and stop");
            var box=Blocks.CHEST.defaultBlockState();
            level.setBlock(c,box,Block.UPDATE_NONE);
            session=PlayerEvents.of(viewer);
            viewer.snapTo(at,180,0);
            check(dispatcher.execute("horror chest",command)==0,"reject visible chest");
            viewer.snapTo(at,0,0);
            level.setBlock(c.above(),Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            check(!session.haunts.startChest(true),"reject blocked lid");
            level.setBlock(c.above(),Blocks.AIR.defaultBlockState(),Block.UPDATE_NONE);
            packets.clear();
            adjacent.clear();
            check(session.haunts.startChest(false),"arm chest range test");
            viewer.snapTo(at.south(8),0,0);
            session.haunts.tick();
            viewer.snapTo(at,0,0);
            for(int t=0;t<100;t++) session.haunts.tick();
            check(lids(packets,1)==0,"leaving and returning cancels the chest");
            check(session.haunts.startChest(false),"schedule private lid");
            for(int t=0;t<99;t++) session.haunts.tick();
            check(lids(packets,1)==0,"require dwell");
            viewer.snapTo(at,180,0);
            session.haunts.tick();
            check(lids(packets,1)==0,"turning around before opening cancels");
            viewer.snapTo(at,0,0);
            session.events.tick();
            for(int t=0;t<100;t++) session.haunts.tick();
            check(lids(packets,1)==1 && session.haunts.active() && !session.events.available(),"natural lid and grace");
            viewer.snapTo(at,180,0);
            for(int t=0;t<29;t++) session.haunts.tick();
            check(lids(packets,0)==0,"turning can catch the open lid");
            session.haunts.tick();
            check(lids(packets,0)==1 && packets.stream().filter(ClientboundSoundPacket.class::isInstance).count()==2
                    && adjacent.isEmpty() && ChestBlockEntity.getOpenCount(level,c)==0,"private lid and sound pair");
            viewer.snapTo(at,0,0);
            level.setBlock(c,box.setValue(ChestBlock.TYPE,ChestType.LEFT),Block.UPDATE_NONE);
            level.setBlock(c.east(),box.setValue(ChestBlock.TYPE,ChestType.RIGHT),Block.UPDATE_NONE);
            packets.clear();
            check(dispatcher.execute("horror chest",command)==1 && lids(packets,1)==2,"open both halves");
            check(PlayerEvents.of(other).haunts.startChest(true),"independent second chest");
            PlayerEvents.stop(viewer);
            check(lids(packets,0)==2 && PlayerEvents.of(other).haunts.active(),"clear only this viewer's double chest");
            System.out.println("NIGHTCHECK OK private chests, occlusion, dwell, double lids and independent stop");
        } finally {
            PlayerEvents.stop(viewer);
            PlayerEvents.stop(other);
            int i=0;
            for (var pos : List.of(d,d.above(),c,c.east(),c.above())) level.setBlock(pos,old.get(i++),Block.UPDATE_NONE);
            CommonClass.random=rng;
            grace_period=grace;
            door_unload_chance=away;
            door_reopen_chance=near;
            haunted_chest_chance=odds;
            haunted_doors_enable=doors;
            haunted_chests_enable=chests;
            escalation_enable=sequence;
            viewer.snapTo(at,0,0);
            other.snapTo(at,0,0);
            packets.clear();
            adjacent.clear();
        }
    }
}
