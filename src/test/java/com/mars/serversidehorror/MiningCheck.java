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

import static com.mars.serversidehorror.EventId.MINING;

public final class MiningCheck {
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }

    public static void commands(net.minecraft.commands.CommandSourceStack op, ServerPlayer guest, BlockPos at,
                                List<net.minecraft.network.protocol.Packet<?>> packets,
                                List<ClientboundSoundPacket> sounds) throws Exception {
        var issuer = op.getPlayerOrException();
        var commands = op.getServer().getCommands().getDispatcher();
        var level = guest.level();
        var deck = at.above(3);
        var before = level.getBlockState(deck);
        String target = "horror target " + guest.getGameProfile().name() + " mining";
        try (var config = new TestSettings()) {
            PlayerEvents.stopAll();
            config.isolate(MINING).set("eventWhitelist", List.of("SomeoneElse")).apply();
            check(before.isAir(), "clear test deck site");
            level.setBlock(deck, Blocks.OAK_PLANKS.defaultBlockState(), Block.UPDATE_NONE);
            issuer.snapTo(deck.above(), 0, 0);
            guest.snapTo(deck.above(), 0, 0);
            sounds.clear();
            packets.clear();
            check(commands.execute("horror mining", op) == 1, "manual mining above a raised deck");
            check(sounds.size() == 1 && sounds.getFirst().getY() < at.getY() - 1 && packets.isEmpty(),
                    "private first hit below the deck");
            check(commands.execute("horror mining", op) == 0, "duplicate miner refused");
            String busy = EventRuntime.of(issuer).lastFailure(MINING);
            PlayerEvents.stop(issuer);
            sounds.clear();
            check(commands.execute(target, op) == 1, "target mining on raised deck");
            check(packets.size() == 1 && packets.getFirst() instanceof ClientboundSoundPacket hit
                    && hit.getSound().value() == SoundEvents.STONE_HIT && hit.getVolume() == 1f
                    && hit.getSource() == SoundSource.BLOCKS, "command sends a clear immediate opening hit");
            PlayerEvents.tick();
            check(packets.size() == 1, "no duplicate hit on first tick");
            for (int i = 1; i < 18; i++) PlayerEvents.tick();
            check(sounds.isEmpty() && packets.stream().filter(ClientboundSoundPacket.class::isInstance).count() >= 4
                    && packets.stream().noneMatch(net.minecraft.network.protocol.game.ClientboundSystemChatPacket.class::isInstance),
                    "target alone hears mining without command feedback");
            PlayerEvents.stop(guest);
            packets.clear();
            issuer.snapTo(at.above(32), 0, 0);
            check(commands.execute("horror mining", op) == 0
                    && !busy.equals(EventRuntime.of(issuer).lastFailure(MINING)), "no tunnel differs from busy");
            PlayerEvents.tick();
            check(sounds.isEmpty() && packets.isEmpty() && level.getBlockState(deck).is(Blocks.OAK_PLANKS),
                    "no floating miner, stale sounds or deck damage");
            System.out.println("NIGHTCHECK OK raised mining commands, private audio and distinct refusals");
        } finally {
            PlayerEvents.stopAll();
            issuer.snapTo(at, 0, 0);
            guest.snapTo(at, 0, 0);
            if (before.isAir()) level.setBlock(deck, before, Block.UPDATE_NONE);
            packets.clear();
            sounds.clear();
        }
    }

    private static void timing(ServerPlayer p, BlockPos at) {
        var pick=new ItemStack(Items.DIAMOND_PICKAXE);
        pick.enchant(p.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.EFFICIENCY),5);
        checkTool(p,at,pick,Blocks.STONE,Blocks.DEEPSLATE,Blocks.IRON_ORE,Blocks.OBSIDIAN,
                Blocks.NETHERRACK,Blocks.DEEPSLATE_DIAMOND_ORE);
        var axe=new ItemStack(Items.DIAMOND_AXE);
        axe.enchant(p.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.EFFICIENCY),5);
        checkTool(p,at,axe,Blocks.OAK_PLANKS,Blocks.SPRUCE_LOG);
        checkTool(p,at,new ItemStack(Items.DIAMOND_SHOVEL),Blocks.DIRT,Blocks.GRAVEL,Blocks.SAND,Blocks.CLAY);
        checkTool(p,at,new ItemStack(Items.SHEARS),Blocks.WOOL.asList().getFirst());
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
            PlayerEvents.of(p).random=new net.minecraft.world.level.levelgen.LegacyRandomSource(0L) {
                @Override public int nextInt(int bound) {
                    return bound==100 ? roll : 0;
                }
            };
            var miner=PhantomMining.KEY.of(p);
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
                p.snapTo(at.north(2),0,0);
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
        PlayerEvents.of(p).random=new net.minecraft.world.level.levelgen.LegacyRandomSource(2L) {
            @Override public int nextInt(int bound) { return bound==100 ? 80 : 0; }
        };
        var miner=PhantomMining.KEY.of(p);
        check(miner.start(true),"retreat start");
        for(int i=0;i<100 && miner.active();i++) miner.tick();
        sounds.clear();
        for(int i=0;i<50;i++) miner.tick();
        check(sounds.size()==5,"retreat count");
        for(int i=0;i<5;i++) check(sounds.get(i).getZ()==at.getZ()-1.5-i,"retreat direction");
        System.out.println("NIGHTCHECK OK approach, gaze, digging, all four responses and retreat");
        PlayerEvents.stop(p);
    }

    private static void watchTests(ServerPlayer p,BlockPos at,List<ClientboundSoundPacket> sounds) {
        for (int roll:new int[]{0,35,65,90}) {
            PlayerEvents.stop(p);
            p.snapTo(at,0,0);
            PlayerEvents.of(p).random=new net.minecraft.world.level.levelgen.LegacyRandomSource(5L) {
                @Override public int nextInt(int bound) { return bound==100 ? roll : 0; }
            };
            var miner=PhantomMining.KEY.of(p);
            check(miner.start(true),"watch start");
            miner.tick();
            p.setYRot(180); // level view along the bearing, not down into the hidden tunnel
            for(int i=0;i<10;i++) miner.tick();
            sounds.clear();
            for(int i=0;i<200;i++) miner.tick();
            check(sounds.isEmpty() && miner.active(),"level gaze must hold silence for every roll "+roll);
            p.setYRot(0);
            for(int i=0;i<6;i++) miner.tick();
            check(!sounds.isEmpty(),"looking away resumes mining");
            p.setYRot(158);
            for(int i=0;i<10;i++) miner.tick();
            sounds.clear();
            for(int i=0;i<40;i++) miner.tick();
            check(sounds.isEmpty() && miner.active(),"second off-center look holds silence");
            EventCatalog.dugAt(p,at.north(3).below());
            miner.tick();
            check(!miner.active(),"excavation interrupts a gaze pause");
        }
        for (int roll:new int[]{35,90}) {
            PlayerEvents.stop(p);
            p.snapTo(at,0,0);
            PlayerEvents.of(p).random=new net.minecraft.world.level.levelgen.LegacyRandomSource(8L) {
                @Override public int nextInt(int bound) { return bound==100 ? roll : 0; }
            };
            var miner=PhantomMining.KEY.of(p);
            check(miner.start(true),"prior approach start");
            miner.tick();
            p.snapTo(at.north(2),0,0);
            miner.tick();
            p.setYRot(180);
            for(int i=0;i<10;i++) miner.tick();
            sounds.clear();
            for(int i=0;i<110;i++) miner.tick();
            check(sounds.isEmpty() && miner.active(),"gaze overrides rush and outlasts timed pause");
            p.setYRot(90);
            for(int i=0;i<6;i++) miner.tick();
            check(!sounds.isEmpty(),"mining restarts after prior approach");
        }
        PlayerEvents.stop(p);
        p.snapTo(at,0,0);
        System.out.println("NIGHTCHECK OK buried miner, sustained and repeated level gaze, release and digging");
    }

    private static void discovery(ServerPlayer p,BlockPos at,List<ClientboundSoundPacket> sounds,
                                  List<ClientboundBlockUpdatePacket> updates) {
        for (int result:new int[]{49,50,75,90}) {
            PlayerEvents.stop(p);
            p.snapTo(at,0,0);
            PlayerEvents.of(p).random=new net.minecraft.world.level.levelgen.LegacyRandomSource(4L) {
                int rolls;
                @Override public int nextInt(int bound) {
                    return bound==100 ? (rolls++==0 ? 35 : result) : 0;
                }
            };
            var miner=PhantomMining.KEY.of(p);
            check(miner.start(true),"discovery start");
            miner.tick();
            p.snapTo(at.north(2),0,0);
            miner.tick(); // suspicious, in a four-second pause
            sounds.clear();
            updates.clear();
            EventCatalog.dugAt(p,at.north(4).below());
            miner.tick();
            check(!miner.active(),"digging interrupts suspicion");
            check(!Footsteps.busy(p) && miner.sprinting()==(result==90),"mining owns its discovery sprint");
            for(int i=0;i<8;i++) miner.tick();
            check((updates.size()==1)==(result==75),"discovery torch");
            check(sounds.size()==(result==90 ? 3 : result==75 || result==50 ? 1 : 0),"discovery audio "+result);
        }
        PlayerEvents.stop(p);
        p.snapTo(at,0,0);
        System.out.println("NIGHTCHECK OK all discovery outcomes after previous suspicion");
    }

    private static void visibility(ServerPlayer player, BlockPos at) {
        var terrain = LoadedTerrain.window(player.level(), at, 13);
        for (var base : BlockPos.betweenClosed(at.offset(-12, -5, -12), at.offset(12, 2, 12))) {
            var top = base.above();
            boolean hidden = !LoadedTerrain.visible(player, base) && !LoadedTerrain.visible(player, top);
            check(terrain.concealedColumn(player, base, top) == hidden, "vanilla ray agreement at " + base);
        }
    }

    public static void run(ServerPlayer p,BlockPos at,List<ClientboundSoundPacket> sounds,
                           List<ClientboundBlockUpdatePacket> updates) {
        var level=p.level();
        var clock=level.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK).getOrThrow(WorldClocks.OVERWORLD);
        long oldTime=level.getOverworldClockTime();
        try (var miningConfig = new TestSettings()) {
            miningConfig.only("mining").set("pacing.graceEnabled", false).apply();
            timing(p,at);
            reactionTests(p,at,sounds);
            watchTests(p,at,sounds);
            discovery(p,at,sounds,updates);
            PlayerEvents.of(p).random=RandomSource.create(123);
            level.clockManager().setTotalTicks(clock,6000);
            check(!TestEvents.fakeMining(p),"outside in daylight");
            var roof=at.above(4);
            level.setBlock(roof,Blocks.GLASS.defaultBlockState(),Block.UPDATE_NONE);
            check(TestEvents.fakeMining(p),"indoors during day");
            level.setBlock(roof,Blocks.AIR.defaultBlockState(),Block.UPDATE_NONE);
            PlayerEvents.tick();
            check(!PhantomMining.KEY.of(p).active(),"emerged into daylight");
            level.clockManager().setTotalTicks(clock,18000);
            var times = new long[64];
            int route = 1;
            for (int attempt=0;attempt<64;attempt++) {
                PlayerEvents.of(p).random = RandomSource.create(123 + attempt);
                sounds.clear();
                long begin = System.nanoTime();
                check(TestEvents.fakeMining(p),"night start");
                times[attempt] = System.nanoTime() - begin;
                for (int i=0;i<10;i++) PlayerEvents.tick();
                var hit=sounds.getFirst();
                var source=BlockPos.containing(hit.getX(),hit.getY(),hit.getZ());
                route = 31 * route + source.subtract(at).hashCode();
                double dist=net.minecraft.world.phys.Vec3.atCenterOf(source).add(0,0.5,0).distanceTo(p.position());
                check(dist>=6 && dist<=12 && sounds.size()>=4 && sounds.get(3).getY()==hit.getY()+1,
                        "start distance and first pair "+dist);
                PlayerEvents.stop(p);
            }
            Arrays.sort(times, 16, times.length); // Skip warmup. Timings are diagnostic only.
            System.out.println("NIGHTCHECK OK daylight, shelter, 64 natural approaches with first pair, route " + route
                    + ", median start " + times[40] / 1000 + " us");
            visibility(p, at);
            // stop() creates a fresh random stream. Exercise every permitted gap deterministically.
            PlayerEvents.of(p).random = new net.minecraft.world.level.levelgen.LegacyRandomSource(723) {
                int gap;
                @Override public int nextInt(int bound) {
                    return bound == 3 ? gap++ % 3 : super.nextInt(bound);
                }
            };
            var delays=new HashSet<Integer>();
            var mining=PhantomMining.KEY.of(p);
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
            System.out.println("NIGHTCHECK OK approach to two blocks and 2-4 tick gaps");
            var startPos=at.north(7).below(3);
            PlayerEvents.stop(p);
            mining=PhantomMining.KEY.of(p);
            check(mining.start(true),"concealment start");
            sounds.clear();
            mining.tick();
            check(sounds.getFirst().getY()==startPos.getY()+0.5,"keeps a solid layer below visible floor");
            level.setBlock(startPos.above(2),Blocks.AIR.defaultBlockState(),Block.UPDATE_NONE);
            for(int i=0;i<9;i++) mining.tick();
            check(sounds.stream().skip(1).noneMatch(pkt->pkt.getX()==startPos.getX()+0.5 &&
                    pkt.getZ()==startPos.getZ()+0.5),"no further hits or breaks on exposed column");
            level.setBlock(startPos.above(2),Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            PlayerEvents.stop(p);
            mining=PhantomMining.KEY.of(p);
            var barrier=startPos.south(2);
            level.setBlock(barrier,Blocks.BEDROCK.defaultBlockState(),Block.UPDATE_NONE);
            check(mining.start(true),"detour start");
            sounds.clear();
            for(int i=0;i<160 && mining.active();i++) mining.tick();
            check(sounds.stream().anyMatch(pkt->pkt.getX()!=at.getX()+0.5)
                    && sounds.stream().anyMatch(pkt->pkt.getZ()>barrier.getZ()+0.5),"detour around bedrock");
            check(sounds.stream().noneMatch(pkt->pkt.getX()==barrier.getX()+0.5 &&
                    pkt.getZ()==barrier.getZ()+0.5),"never excavate bedrock");
            level.setBlock(barrier,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            System.out.println("NIGHTCHECK OK exposed faces stop mid-swing and path detours sideways around bedrock");
            for (var invalid:List.of(Blocks.AIR,Blocks.WATER,Blocks.BEDROCK)) {
                PlayerEvents.stop(p);
                mining=PhantomMining.KEY.of(p);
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
            mining=PhantomMining.KEY.of(p);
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
            mining=PhantomMining.KEY.of(p);
            updates.clear();
            mining.ending(MINING.options(Tuning.Mining.class).endings().select(55));
            for(int i=0;i<7;i++) mining.tick();
            check(updates.isEmpty(),"torch placed too early");
            for(int i=7;i<16 && updates.isEmpty();i++) mining.tick();
            check(updates.size()==1 && updates.getFirst().getBlockState().is(Blocks.REDSTONE_TORCH)
                    && updates.getFirst().getPos().equals(at.north(2)) && level.isEmptyBlock(at.north(2)),"private torch behind");
            for(int i=0;i<600;i++) mining.tick();
            check(updates.size()==2 && updates.getLast().getBlockState().isAir(),"torch expiry");
            mining.ending(MINING.options(Tuning.Mining.class).endings().select(79));
            for(int i=0;i<16;i++) mining.tick();
            PlayerEvents.stop(p);
            check(updates.size()==4 && updates.getLast().getBlockState().isAir(),"torch stop");
            mining=PhantomMining.KEY.of(p);
            mining.ending(MINING.options(Tuning.Mining.class).endings().select(55));
            for(int i=0;i<16;i++) mining.tick();
            var site=updates.getLast().getPos();
            check(updates.size()==5 && level.isEmptyBlock(site),"private torch in real air");
            try {
                level.setBlock(site,Blocks.TORCH.defaultBlockState(),Block.UPDATE_NONE);
                mining.tick();
                PlayerEvents.stop(p);
                check(updates.size()==6 && updates.getLast().getBlockState().is(Blocks.TORCH)
                        && level.getBlockState(site).is(Blocks.TORCH),"cleanup reveals a newly placed real torch");
            } finally {
                level.setBlock(site,Blocks.AIR.defaultBlockState(),Block.UPDATE_NONE);
            }
            mining=PhantomMining.KEY.of(p);
            mining.ending(MINING.options(Tuning.Mining.class).endings().select(95));
            check(mining.sprinting() && !Footsteps.busy(p),"isolated sprint job");
            sounds.clear();
            for (int i=0;i<24;i++) PlayerEvents.tick();
            check(sounds.size()==6 && !Footsteps.busy(p) && !mining.sprinting(),"direct sprint ending");
            System.out.println("NIGHTCHECK OK private torch, expiry, cancellation and sprint");
        } finally {
            PlayerEvents.stop(p);
            p.snapTo(at,0,0);
            sounds.clear();
            level.clockManager().setTotalTicks(clock,oldTime);
        }
    }
}
