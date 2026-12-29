package com.mars.serversidehorror;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.*;
import net.minecraft.server.network.*;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import static com.mars.serversidehorror.ServersideHorrorConfig.*;

final class StuckDoorCheck {
    private static void check(boolean ok,String label) {
        if (!ok) throw new AssertionError("stuck door: "+label);
    }

    private static void place(ServerLevel level,BlockPos pos,BlockState lower) {
        level.setBlock(pos,lower,Block.UPDATE_NONE);
        level.setBlock(pos.above(),lower.setValue(DoorBlock.HALF,DoubleBlockHalf.UPPER),Block.UPDATE_NONE);
    }

    private static void click(ServerPlayer player,BlockPos pos) {
        var level=player.level();
        var hit=new BlockHitResult(Vec3.atCenterOf(pos),Direction.NORTH,pos,false);
        level.getBlockState(pos).useWithoutItem(level,player,hit);
    }

    private static void advance(int ticks) {
        for (int i=0;i<ticks;i++) PlayerEvents.tick();
    }

    static void run(ServerPlayer p,BlockPos at,List<ClientboundSoundPacket> sounds) {
        var level=p.level();
        var server=level.getServer();
        var saved=server.overworld().getDataStorage().computeIfAbsent(SavedDataHorror.TYPE);
        long before=saved.doorReadyAt(p.getUUID());
        boolean enabled=stuck_door_enable;
        int grace=grace_period, chance=stuck_door_chance, cooldown=stuck_door_cooldown_seconds;
        var profile=new GameProfile(UUID.randomUUID(),"DoorTester");
        var other=new ServerPlayer(server,level,profile,ClientInformation.createDefault());
        var packets=new ArrayList<Packet<?>>();
        new ServerGamePacketListenerImpl(server,new Connection(PacketFlow.SERVERBOUND),other,
                CommonListenerCookie.createInitial(profile,false)) {
            @Override public void send(Packet<?> packet) { packets.add(packet); }
        };
        var left=at.south(2);
        var right=left.east();
        var old=new HashMap<BlockPos,BlockState>();
        for (var pos : List.of(left,left.above(),right,right.above())) old.put(pos,level.getBlockState(pos));
        var door=Blocks.SPRUCE_DOOR.defaultBlockState().setValue(DoorBlock.FACING,Direction.NORTH)
                .setValue(DoorBlock.HINGE,DoorHingeSide.LEFT);
        server.getPlayerList().getPlayers().add(other);
        try {
            PlayerEvents.stop(p);
            p.snapTo(at,0,0);
            other.snapTo(at,0,0);
            stuck_door_enable=true;
            stuck_door_chance=1;
            stuck_door_cooldown_seconds=1800;
            grace_period=100000;
            place(level,left,door);
            click(p,left);
            check(level.getBlockState(left).getValue(DoorBlock.OPEN),"world grace");
            grace_period=-1;
            for (var block : List.of(Blocks.OAK_DOOR,Blocks.CHERRY_DOOR,Blocks.POPLAR_DOOR,Blocks.IRON_DOOR)) {
                place(level,left,block.defaultBlockState());
                click(p,left);
                check(!PlayerEvents.of(p).stuck.active(),"excluded "+block);
            }
            place(level,left,door.setValue(DoorBlock.POWERED,true));
            click(p,left);
            check(!PlayerEvents.of(p).stuck.active(),"powered");
            place(level,left,door);
            p.setLastHurtMob(other);
            click(p,left);
            check(!PlayerEvents.of(p).stuck.active(),"outgoing combat");
            p.setLastHurtMob(null);
            place(level,left,door);
            place(level,right,door.setValue(DoorBlock.HINGE,DoorHingeSide.RIGHT));
            packets.clear();
            sounds.clear();
            click(p,left.above());
            check(PlayerEvents.of(p).stuck.active(),"natural start from top");
            long until=server.overworld().getLevelData().getGameTime()+36000;
            check(saved.doorReadyAt(p.getUUID())==until && saved.doorReadyAt(other.getUUID())==0,"personal cooldown");
            var encoded=SavedDataHorror.CODEC.encodeStart(JsonOps.INSTANCE,saved).getOrThrow();
            check(SavedDataHorror.CODEC.parse(JsonOps.INSTANCE,encoded).getOrThrow().doorReadyAt(p.getUUID())==until,
                    "saved cooldown");
            for (int tick=1;tick<=42;tick++) {
                advance(1);
                if (tick==8 || tick==27 || tick==41) click(p,right);
                int count=tick<20 ? 0 : tick<27 ? 1 : tick<35 ? 2 : 3;
                check(sounds.size()==count,"pound timing at "+tick);
                check(!level.getBlockState(left).getValue(DoorBlock.OPEN)
                        && !level.getBlockState(right).getValue(DoorBlock.OPEN),"both leaves stay closed");
                check(PlayerEvents.of(p).stuck.active()==(tick<42),"release at 42");
            }
            check(sounds.stream().allMatch(q -> q.getSound().value()==SoundEvents.ZOMBIE_ATTACK_WOODEN_DOOR
                    && q.getSource()==SoundSource.BLOCKS && q.getX()==left.getX()+0.5
                    && q.getZ()==left.getZ()+0.5 && q.getY()==left.getY()+1.5),"private heavy pounding at door");
            check(packets.stream().noneMatch(q -> q instanceof ClientboundSoundPacket
                    || q instanceof ClientboundBlockUpdatePacket),"neighbor sees no lock or sound");
            PlayerEvents.stop(p);
            click(p,right);
            check(level.getBlockState(right).getValue(DoorBlock.OPEN),"normal click after release and session reset");
            place(level,right,door.setValue(DoorBlock.HINGE,DoorHingeSide.RIGHT));
            stuck_door_enable=false;
            var op=server.createCommandSourceStack().withEntity(p).withPermission(LevelBasedPermissionSet.GAMEMASTER);
            try {
                check(server.getCommands().getDispatcher().execute("horror door",op)==1,"manual command");
            } catch (Exception e) { throw new AssertionError(e); }
            sounds.clear();
            click(p,left);
            check(PlayerEvents.of(p).stuck.active(),"preview bypasses natural gates");
            stuck_door_enable=true;
            click(other,right.above());
            check(level.getBlockState(right).getValue(DoorBlock.OPEN) && !PlayerEvents.of(p).stuck.active()
                    && !PlayerEvents.of(other).stuck.active(),"second player opens companion door normally");
            // The real opening broadcasts a normal door sound to nearby players.
            check(sounds.stream().noneMatch(q -> q.getSound().value()==SoundEvents.ZOMBIE_ATTACK_WOODEN_DOOR),
                    "normal door opening only");
            sounds.clear();
            advance(45);
            check(sounds.isEmpty(),"no delayed hits after real opening");
            place(level,right,door.setValue(DoorBlock.HINGE,DoorHingeSide.RIGHT));
            for (int test=0;test<5;test++) {
                place(level,left,door);
                p.snapTo(at,0,0);
                PlayerEvents.of(p).stuck.arm();
                click(p,left);
                check(PlayerEvents.of(p).stuck.active(),"interrupt setup "+test);
                switch (test) {
                    case 0 -> level.setBlock(left.above(),Blocks.AIR.defaultBlockState(),Block.UPDATE_NONE);
                    case 1 -> place(level,left,door.setValue(DoorBlock.POWERED,true));
                    case 2 -> p.snapTo(at.north(10),0,0);
                    case 3 -> p.setLastHurtByMob(other);
                    case 4 -> PlayerEvents.stop(p);
                }
                advance(45);
                check(sounds.isEmpty() && !PlayerEvents.of(p).stuck.active(),"interruption "+test);
                p.setLastHurtByMob(null);
            }
            System.out.println("NIGHTCHECK stuck door PASS: 20/27/35, release 42, double doors, privacy, combat, cooldown and cancellation");
        } finally {
            p.setLastHurtByMob(null);
            p.setLastHurtMob(null);
            PlayerEvents.stop(p);
            PlayerEvents.stop(other);
            server.getPlayerList().getPlayers().remove(other);
            old.forEach((pos,state)->level.setBlock(pos,state,Block.UPDATE_NONE));
            p.snapTo(at,0,0);
            saved.setDoorReadyAt(p.getUUID(),before);
            grace_period=grace;
            stuck_door_enable=enabled;
            stuck_door_chance=chance;
            stuck_door_cooldown_seconds=cooldown;
            sounds.clear();
        }
    }
}
