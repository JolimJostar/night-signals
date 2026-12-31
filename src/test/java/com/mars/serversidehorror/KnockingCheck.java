package com.mars.serversidehorror;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import static com.mars.serversidehorror.EventId.KNOCKING;
import static com.mars.serversidehorror.EventOutcome.Phase.*;

public final class KnockingCheck {
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError("knocking " + label);
    }

    private static void advance(int ticks) {
        for (int i = 0; i < ticks; i++) PlayerEvents.tick();
    }

    private static List<ClientboundSoundPacket> cues(List<Packet<?>> packets) {
        return packets.stream().filter(ClientboundSoundPacket.class::isInstance)
                .map(ClientboundSoundPacket.class::cast).toList();
    }

    public static void run(CommandSourceStack op, ServerPlayer first, ServerPlayer viewer, BlockPos base,
                           List<Packet<?>> packets, List<ClientboundSoundPacket> sounds) throws Exception {
        var level = viewer.level();
        var at = base.above(9);
        var door = at.south(6);
        var glass = at.east(6).above();
        var back = at.north(4);
        var wood = Blocks.OAK_DOOR.defaultBlockState();
        var top = wood.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER);
        var pane = Blocks.STAINED_GLASS_PANE.blue().defaultBlockState();
        var air = Blocks.AIR.defaultBlockState();
        var stone = Blocks.STONE.defaultBlockState();
        var old = new HashMap<BlockPos, BlockState>();
        java.util.function.BiConsumer<BlockPos,BlockState> put = (pos, state) -> {
            old.putIfAbsent(pos, level.getBlockState(pos));
            level.setBlock(pos, state, Block.UPDATE_NONE);
        };
        var dispatcher = op.getServer().getCommands().getDispatcher();
        var cmd = "horror target " + viewer.getScoreboardName() + " knock";
        PlayerEvents.stop(first);
        PlayerEvents.stop(viewer);
        try (var config = new TestSettings()) {
            config.isolate(KNOCKING).only("knocking").set("events.knocking.oneIn", 1)
                    .set("events.knocking.tuning.minResponseTicks", 20)
                    .set("events.knocking.tuning.maxResponseTicks", 20).apply();
            first.snapTo(at, 0, 0);
            viewer.snapTo(at, 0, 0);
            var session = PlayerEvents.of(viewer);
            session.random = RandomSource.create(40);
            var runtime = session.runtime;
            var phases = new ArrayList<EventOutcome.Phase>();
            runtime.observe(event -> phases.add(event.phase()));
            put.accept(door.below(), stone);
            put.accept(door.north().below(), stone);
            put.accept(glass.west().below(2), stone);
            put.accept(door, wood);
            put.accept(door.above(), top);
            put.accept(glass, pane);
            packets.clear();
            sounds.clear();
            ScanBudget.beginTick();
            check(dispatcher.execute(cmd + " door", op) == 1 && cues(packets).size() == 1
                    && cues(packets).getFirst().getSound().value() == SoundEvents.WOOD_HIT, "private door");
            advance(14);
            check(!phases.contains(DISCOVERED), "no early gaze");
            advance(1);
            check(phases.equals(List.of(STARTED, DISCOVERED)), "15 ticks looking at the door");
            put.accept(door, air);
            put.accept(door.above(), air);
            packets.clear();
            advance(19);
            check(cues(packets).isEmpty(), "respect delay after source removal");
            advance(1);
            check(cues(packets).size() == 1 && cues(packets).getFirst().getSound().value() == SoundEvents.WOOD_STEP,
                    "empty room and no floor still get a step");
            advance(50);
            check(phases.equals(List.of(STARTED, DISCOVERED, COMPLETED)) && cues(packets).size() >= 3
                    && sounds.isEmpty(), "one private response after losing the door");

            // Only one alternative to steps. The previous response is excluded whenever possible.
            put.accept(back.below(), stone);
            put.accept(back, Blocks.CHEST.defaultBlockState());
            viewer.snapTo(at, -90, 0);
            phases.clear();
            packets.clear();
            check(dispatcher.execute(cmd + " window", op) == 1
                    && cues(packets).getFirst().getSound().value() == SoundEvents.GLASS_HIT, "stained window");
            advance(15);
            check(phases.contains(DISCOVERED), "watch pane");
            viewer.snapTo(at, 0, 0);
            put.accept(glass, air);
            packets.clear();
            advance(20);
            check(packets.stream().anyMatch(p -> p instanceof ClientboundBlockEventPacket lid
                    && lid.getPos().equals(back) && lid.getB1() == 1) && cues(packets).size() == 1,
                    "window investigation opens unseen chest");
            viewer.snapTo(at, 180, 0);
            advance(1);
            check(runtime.has(KNOCKING), "turning around can catch lid open");
            advance(140);
            check(packets.stream().anyMatch(p -> p instanceof ClientboundBlockEventPacket lid && lid.getB1() == 0)
                    && level.getBlockState(back).is(Blocks.CHEST) && sounds.isEmpty(), "private lid restored");
            put.accept(back, air);
            put.accept(door, wood);
            put.accept(door.above(), top);
            viewer.snapTo(at, 0, 0);
            check(dispatcher.execute(cmd + " door", op) == 1, "arm door click");
            viewer.snapTo(door.north(4), 0, 0);
            var upper = door.above();
            level.getBlockState(upper).useWithoutItem(level, viewer,
                    new BlockHitResult(Vec3.atCenterOf(upper), Direction.NORTH, upper, false));
            check(level.getBlockState(door).getValue(DoorBlock.OPEN) && phases.getLast() == DISCOVERED,
                    "real opening at reach before proximity");
            // Vanilla broadcasts the real door opening to bystanders. Isolate the private reply.
            sounds.clear();
            packets.clear();
            advance(20);
            check(cues(packets).size() == 1, "door use always answered");
            advance(45);
            put.accept(door, wood);
            put.accept(upper, top);
            put.accept(back, wood.setValue(DoorBlock.OPEN, true));
            put.accept(back.above(), top.setValue(DoorBlock.OPEN, true));
            viewer.snapTo(at, 0, 0);
            check(dispatcher.execute(cmd + " door", op) == 1, "rear door in range");
            advance(35);
            check(packets.stream().anyMatch(p -> p instanceof ClientboundBlockUpdatePacket update
                    && update.getPos().equals(back) && update.getBlockState() == wood)
                    && level.getBlockState(back).getValue(DoorBlock.OPEN), "private door closes without edits");
            packets.clear();
            put.accept(back, stone);
            advance(1);
            check(packets.stream().anyMatch(p -> p instanceof ClientboundBlockUpdatePacket update
                    && update.getPos().equals(back) && update.getBlockState() == stone),
                    "restore live replacement, never stale door");
            put.accept(back, air);
            put.accept(back.above(), air);
            put.accept(glass, Blocks.GLASS.defaultBlockState());
            viewer.snapTo(at, 180, 0);
            phases.clear();
            check(dispatcher.execute(cmd + " window", op) == 1, "full glass");
            viewer.snapTo(at.east(3), 180, 0);
            advance(1);
            check(phases.contains(DISCOVERED), "approach without gaze");
            viewer.snapTo(at, 0, 0);
            advance(70);
            put.accept(at.below(2), stone);
            put.accept(at.below(3), stone);
            check(dispatcher.execute(cmd + " door", op) == 1, "mining test");
            advance(15);
            packets.clear();
            advance(52);
            check(cues(packets).size() == 9 && cues(packets).getFirst().getY() == at.getY() - 2.5
                    && level.getBlockState(at.below(3)) == stone, "concealed mining without excavation");
            put.accept(at.below(2), air);
            put.accept(at.below(3), air);
            // First force the no-target fallback again, then add an unseen second window during the delay.
            check(dispatcher.execute(cmd + " door", op) == 1, "reset to footsteps");
            advance(90);
            check(dispatcher.execute(cmd + " door", op) == 1, "second window test");
            advance(15);
            put.accept(back.north().below(), stone);
            put.accept(back.above(), pane);
            packets.clear();
            advance(27);
            check(cues(packets).size() == 2 && cues(packets).stream().allMatch(c ->
                    c.getSound().value() == SoundEvents.GLASS_HIT && c.getZ() == back.getZ() + .5),
                    "two taps at a different window selected after investigation");
            put.accept(back.above(), air);
            viewer.snapTo(at, 180, 0);
            phases.clear();
            check(dispatcher.execute(cmd, op) == 1, "any source");
            advance(400);
            check(phases.equals(List.of(STARTED, COMPLETED)), "ignored knock ends quietly");
            viewer.snapTo(at, 0, 0);
            check(dispatcher.execute(cmd + " door", op) == 1, "stop test");
            advance(15);
            PlayerEvents.stop(viewer);
            packets.clear();
            advance(100);
            check(packets.isEmpty() && phases.getLast() == CANCELLED, "stop cancels response");
            check(sounds.isEmpty(), "no private follow-ups leaked after vanilla opening");
            check(dispatcher.execute("horror knock door", op) == 1, "self command accepted");
            check(sounds.size() == 1 && packets.isEmpty(), "self command private");
            PlayerEvents.stop(first);
            config.set("events.knocking.tuning.volume", 0).apply();
            check(dispatcher.execute(cmd, op) == 0, "muted request refused");
            config.set("events.knocking.tuning.volume", .8).apply();
            var natural = EventRuntime.of(viewer);
            natural.tick();
            check(natural.has(KNOCKING) && natural.coolingDown(KNOCKING) && !natural.pacing.available(),
                    "natural start commits cooldown and grace");
            config.set("events.knocking.enabled", false).apply();
            packets.clear();
            advance(100);
            check(!natural.has(KNOCKING) && packets.isEmpty(), "disabling cancels pending work");
            System.out.println("NIGHTCHECK OK knocking door, glass, fallback, investigation, private replies and cleanup");
        } finally {
            PlayerEvents.stop(first);
            PlayerEvents.stop(viewer);
            old.forEach((pos, state) -> level.setBlock(pos, state, Block.UPDATE_NONE));
            first.snapTo(base, 0, 0);
            viewer.snapTo(base, 0, 0);
            packets.clear();
            sounds.clear();
        }
    }
}
