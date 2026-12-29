package com.mars.serversidehorror;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.clock.WorldClocks;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import static com.mars.serversidehorror.CommonClass.*;

public final class MiningCheck {
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }

    private static void timing(ServerPlayer p, BlockPos at) {
        var pick=new ItemStack(Items.DIAMOND_PICKAXE);
        pick.enchant(p.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.EFFICIENCY),5);
        checkTool(p,at,pick,Blocks.STONE,Blocks.DEEPSLATE,Blocks.IRON_ORE,Blocks.OBSIDIAN,
                Blocks.OAK_PLANKS,Blocks.NETHERRACK,Blocks.DEEPSLATE_DIAMOND_ORE,Blocks.SAND);
        checkTool(p,at,new ItemStack(Items.DIAMOND_SHOVEL),Blocks.DIRT,Blocks.GRAVEL);
    }

    private static void checkTool(ServerPlayer p, BlockPos at, ItemStack tool, Block... blocks) {
        p.setItemSlot(EquipmentSlot.MAINHAND,tool);
        p.setOnGround(true);
        tool.forEachModifier(EquipmentSlot.MAINHAND,(key,mod)->p.getAttribute(key).addTransientModifier(mod));
        try {
            for (var block:blocks) {
                var state=block.defaultBlockState();
                int expected=(int)Math.ceil(1.0/state.getDestroyProgress(p,p.level(),at));
                int ticks=PhantomMining.breakTicks(state,p.level(),at);
                check(ticks==expected,block+" expected "+expected+" got "+ticks);
                System.out.println("NIGHTCHECK OK "+tool.getItem()+" "+block+" "+ticks+" ticks");
            }
        } finally {
            tool.forEachModifier(EquipmentSlot.MAINHAND,(key,mod)->p.getAttribute(key).removeModifier(mod.id()));
            p.setItemSlot(EquipmentSlot.MAINHAND,ItemStack.EMPTY);
        }
    }

    private static void reactionTests(ServerPlayer p, BlockPos at, List<ClientboundSoundPacket> sounds) {
        for (int roll:new int[]{0,35,65,90}) {
            PlayerEvents.stop(p);
            p.snapTo(at,0,0);
            random=new net.minecraft.world.level.levelgen.LegacyRandomSource(0L) {
                @Override public int nextInt(int bound) {
                    return bound==100 ? roll : 0;
                }
            };
            var miner=PlayerEvents.of(p).mining;
            check(miner.start(true),"reaction start");
            miner.tick();
            sounds.clear();
            if (roll==0) {
                p.snapTo(at.north(2),0,0);
                miner.tick();
                check(!miner.active() && sounds.isEmpty(),"approach stops mining");
            } else if (roll==65) {
                p.setYRot(180);
                p.setXRot(27);
                for (int i=0;i<20;i++) miner.tick();
                check(miner.active() && !sounds.isEmpty(),"heard mining before investigation");
                sounds.clear();
                for (int i=0;i<25;i++) miner.tick();
                check(miner.active() && sounds.isEmpty(),"waits while watched");
                p.setYRot(0);
                for (int i=0;i<4;i++) miner.tick();
                check(!sounds.isEmpty(),"resumes after looking away");
            } else {
                PlayerEvents.dugAt(p,at.north(2));
                if (roll==35) {
                    for (int i=0;i<80;i++) miner.tick();
                    check(miner.active() && sounds.isEmpty(),"four-second investigation pause");
                    miner.tick();
                    miner.tick();
                    check(sounds.size()==1,"resumes interrupted swing");
                } else {
                    for (int i=0;i<5;i++) miner.tick();
                    check(sounds.size()==3 && sounds.get(0).getSound().value()==SoundEvents.STONE_BREAK
                            && sounds.get(1).getSound().value()==SoundEvents.STONE_HIT
                            && sounds.get(2).getSound().value()==SoundEvents.STONE_BREAK,"shorter gap without faster swings");
                }
            }
        }
        PlayerEvents.stop(p);
        p.snapTo(at,0,0);
        random=new net.minecraft.world.level.levelgen.LegacyRandomSource(2L) {
            @Override public int nextInt(int bound) { return bound==100 ? 80 : 0; }
        };
        var miner=PlayerEvents.of(p).mining;
        check(miner.start(true),"retreat start");
        for(int i=0;i<100 && miner.active();i++) miner.tick();
        sounds.clear();
        for(int i=0;i<50;i++) miner.tick();
        check(sounds.size()==5,"retreat count");
        for(int i=0;i<5;i++) check(sounds.get(i).getZ()==at.getZ()-1.5-i,"retreat direction");
        System.out.println("NIGHTCHECK OK approach, gaze, digging, all four responses and retreat");
        PlayerEvents.stop(p);
    }

    public static void run(ServerPlayer p,BlockPos at,List<ClientboundSoundPacket> sounds,
                           List<ClientboundBlockUpdatePacket> updates) {
        var level=p.level();
        var clock=level.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK).getOrThrow(WorldClocks.OVERWORLD);
        long oldTime=level.getOverworldClockTime();
        var oldRandom=random;
        try {
            timing(p,at);
            reactionTests(p,at,sounds);
            random=RandomSource.create(123);
            level.clockManager().setTotalTicks(clock,6000);
            check(!fakeMining(p),"outside in daylight");
            var roof=at.above(4);
            level.setBlock(roof,Blocks.GLASS.defaultBlockState(),Block.UPDATE_NONE);
            check(fakeMining(p),"indoors during day");
            level.setBlock(roof,Blocks.AIR.defaultBlockState(),Block.UPDATE_NONE);
            PlayerEvents.tick();
            check(!PlayerEvents.of(p).mining.active(),"emerged into daylight");
            level.clockManager().setTotalTicks(clock,18000);
            for (int attempt=0;attempt<64;attempt++) {
                sounds.clear();
                check(fakeMining(p),"night start");
                for (int i=0;i<10;i++) PlayerEvents.tick();
                var hit=sounds.getFirst();
                var source=BlockPos.containing(hit.getX(),hit.getY(),hit.getZ());
                double dist=net.minecraft.world.phys.Vec3.atCenterOf(source).add(0,0.5,0).distanceTo(p.position());
                check(dist>=6 && dist<=12 && sounds.size()>=4 && sounds.get(3).getY()==hit.getY()+1,
                        "start distance and first pair "+dist);
                PlayerEvents.stop(p);
            }
            System.out.println("NIGHTCHECK OK daylight, shelter, 64 natural approaches with first pair");
            var delays=new HashSet<Integer>();
            var mining=PlayerEvents.of(p).mining;
            check(mining.start(true) && !mining.start(true),"manual mining cannot overlap");
            sounds.clear();
            int start=-1, end=-1, count=0;
            for (int t=0;t<120 && mining.active();t++) {
                int before=sounds.size();
                PlayerEvents.tick();
                if (sounds.size()==before) continue;
                var pkt=sounds.get(before);
                check(pkt.getSource()==SoundSource.BLOCKS && pkt.getZ()==at.getZ()-6.5+count/2,"path toward player");
                if (pkt.getSound().value()==SoundEvents.STONE_HIT) {
                    if (end>=0) delays.add(t-end);
                    check(pkt.getVolume()==0.25f && pkt.getPitch()>=0.475f && pkt.getPitch()<=0.525f,"hit parameters");
                    start=t;
                } else {
                    check(pkt.getSound().value()==SoundEvents.STONE_BREAK && t-start==2 && pkt.getVolume()==1f
                            && pkt.getPitch()>=0.95f && pkt.getPitch()<=1.05f,"fixed break duration and volume");
                    end=t;
                    count++;
                }
            }
            check(count==12 && delays.equals(Set.of(2,3,4)),"12 breaks with short randomized gaps "+count+" "+delays);
            mining.clearTorch();
            Footsteps.stop(p);
            System.out.println("NIGHTCHECK OK approach to two blocks and 2-4 tick gaps");
            var startPos=at.north(7).below(2);
            for (var invalid:List.of(Blocks.AIR,Blocks.WATER,Blocks.BEDROCK)) {
                PlayerEvents.stop(p);
                mining=PlayerEvents.of(p).mining;
                check(mining.start(true),"solid start");
                sounds.clear();
                mining.tick();
                level.setBlock(startPos.above(),invalid.defaultBlockState(),Block.UPDATE_NONE);
                for(int i=0;i<5;i++) mining.tick();
                check(sounds.stream().noneMatch(pkt->pkt.getZ()==startPos.getZ()+0.5 && pkt.getSound().value()==SoundEvents.STONE_BREAK),
                        "invalidated pair "+invalid);
                level.setBlock(startPos.above(),Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            }
            System.out.println("NIGHTCHECK OK recheck air, water and bedrock before break");
            PlayerEvents.stop(p);
            mining=PlayerEvents.of(p).mining;
            check(mining.start(true),"reroute start");
            sounds.clear();
            mining.tick();
            var hole=startPos.south();
            level.setBlock(hole,Blocks.AIR.defaultBlockState(),Block.UPDATE_NONE);
            p.snapTo(at.east(),0,0);
            for(int i=0;i<13;i++) mining.tick();
            var redirected=sounds.get(4);
            check(redirected.getX()==at.getX()+1.5 && redirected.getZ()==at.getZ()-6.5,
                    "approach turns toward moved listener around air");
            level.setBlock(hole,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            p.snapTo(at,0,0);
            System.out.println("NIGHTCHECK OK reroute around air toward moving listener");
            PlayerEvents.stop(p);
            mining=PlayerEvents.of(p).mining;
            updates.clear();
            mining.finish(55);
            check(updates.size()==1 && updates.getFirst().getBlockState().is(Blocks.REDSTONE_TORCH)
                    && updates.getFirst().getPos().equals(at.north(2)) && level.isEmptyBlock(at.north(2)),"private torch behind");
            for(int i=0;i<600;i++) mining.tick();
            check(updates.size()==2 && updates.getLast().getBlockState().isAir(),"torch expiry");
            mining.finish(79);
            PlayerEvents.stop(p);
            check(updates.size()==4 && updates.getLast().getBlockState().isAir(),"torch stop");
            mining.finish(95);
            sounds.clear();
            for (int i=0;i<24;i++) Footsteps.tick();
            check(sounds.size()==6 && !Footsteps.busy(p),"direct sprint ending");
            System.out.println("NIGHTCHECK OK private torch, expiry, cancellation and sprint");
        } finally {
            PlayerEvents.stop(p);
            p.snapTo(at,0,0);
            sounds.clear();
            level.clockManager().setTotalTicks(clock,oldTime);
            random=oldRandom;
        }
    }
}
