package com.mars.serversidehorror;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.FilteredText;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.RotationSegment;
import net.minecraft.world.level.storage.LevelData;

import static com.mars.serversidehorror.EventId.BED_SIGN;
import static com.mars.serversidehorror.SettingsCheck.require;
import static net.minecraft.world.level.block.entity.SignTextSlot.*;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.*;

public final class BedSignCheck {
    private static void spawn(ServerPlayer player, BlockPos pos, boolean forced) {
        var point = LevelData.RespawnData.of(player.level().dimension(), pos, 0, 0);
        player.setRespawnPosition(new ServerPlayer.RespawnConfig(point, forced), false);
    }

    public static void run(CommandSourceStack op, ServerPlayer p, ServerPlayer other, BlockPos at) throws Exception {
        var world = p.level();
        var commands = op.getServer().getCommands().getDispatcher();
        var previous = p.getRespawnConfig();
        var second = other.getRespawnConfig();
        var foot = at.east(4);
        var head = foot.north();
        var dest = foot.south();
        var source = foot.east(2);
        var floor = dest.below();
        var old = new HashMap<BlockPos, BlockState>();
        for (var pos : List.of(head, foot, source, dest, floor, source.below()))
            old.put(pos, world.getBlockState(pos));
        PlayerEvents.stop(p);
        PlayerEvents.stop(other);
        try (var config = new TestSettings()) {
            config.only("bed_sign").isolate(BED_SIGN).set("events.bed_sign.oneIn", 1).apply();
            var bed = Blocks.BED.red().defaultBlockState().setValue(HORIZONTAL_FACING, Direction.NORTH);
            world.setBlock(head, bed.setValue(BED_PART, BedPart.HEAD), Placement.FLAGS);
            world.setBlock(foot, bed.setValue(BED_PART, BedPart.FOOT), Placement.FLAGS);
            world.setBlock(floor, Blocks.STONE.defaultBlockState(), Placement.FLAGS);
            world.setBlock(source.below(), Blocks.STONE.defaultBlockState(), Placement.FLAGS);
            world.setBlock(dest, Blocks.AIR.defaultBlockState(), Placement.FLAGS);
            spawn(p, head, false);
            spawn(other, foot, false);
            world.setBlock(source, Blocks.OAK_SIGN.defaultBlockState(), Placement.FLAGS);
            var sign = (SignBlockEntity)world.getBlockEntity(source);
            var history = SignHistory.of(p);
            var empty = FilteredText.passThrough("");
            var lines = List.of(empty, FilteredText.passThrough("Я дома"), empty, FilteredText.fullyFiltered("Секрет"));
            var reverse = List.of(FilteredText.passThrough("Назад"), empty, empty, empty);
            sign.setAllowedPlayerEditor(p.getUUID());
            sign.updateSignText(other, FRONT, lines);
            sign.updateSignText(p, FRONT, List.of(empty, FilteredText.passThrough("  "), empty, empty));
            require(history.messages(p.getUUID()).isEmpty() && history.messages(other.getUUID()).isEmpty()
                    && commands.execute("horror bedsign",op)==0, "denied edits and blank signs excluded");
            sign.setAllowedPlayerEditor(p.getUUID());
            sign.updateSignText(p, FRONT, lines);
            sign.setAllowedPlayerEditor(other.getUUID());
            sign.updateSignText(other, FRONT, lines);
            require(history.messages(other.getUUID()).isEmpty(), "unchanged text never changes authorship");
            sign.setAllowedPlayerEditor(other.getUUID());
            sign.updateSignText(other, BACK, reverse);
            require(history.messages(p.getUUID()).size()==1 && history.messages(other.getUUID()).size()==1,
                    "edits on opposite sides saved by author");
            config.set("privacy.recordSigns", false).apply();
            sign.setAllowedPlayerEditor(p.getUUID());
            sign.updateSignText(p, FRONT, reverse);
            require(history.messages(p.getUUID()).size()==1 && commands.execute("horror bedsign",op)==0,
                    "privacy switch blocks recording and replay");
            config.set("privacy.recordSigns", true).set("capabilities.worldEdits",false).apply();
            require(commands.execute("horror bedsign",op)==0, "world edits disabled");
            config.set("capabilities.worldEdits",true).apply();
            spawn(p, head, true);
            require(commands.execute("horror bedsign",op)==0, "forced spawn skipped");
            p.setRespawnPosition(new ServerPlayer.RespawnConfig(
                    LevelData.RespawnData.of(Level.NETHER,head,0,0),false),false);
            require(commands.execute("horror bedsign",op)==0, "wrong dimension skipped");
            spawn(p, head, false);
            world.setBlock(foot, Blocks.AIR.defaultBlockState(), Placement.FLAGS);
            require(commands.execute("horror bedsign",op)==0, "missing half");
            for (var wrong : List.of(bed.setValue(BED_PART, BedPart.HEAD),
                    bed.setValue(BED_PART, BedPart.FOOT).setValue(HORIZONTAL_FACING, Direction.WEST),
                    Blocks.BED.blue().defaultBlockState().setValue(HORIZONTAL_FACING, Direction.NORTH)
                            .setValue(BED_PART, BedPart.FOOT))) {
                world.setBlock(foot, wrong, Placement.FLAGS);
                require(commands.execute("horror bedsign", op) == 0 && world.isEmptyBlock(dest)
                        && world.getBlockState(foot) == wrong, "mismatched bed halves stay untouched");
            }
            world.setBlock(foot, bed.setValue(BED_PART, BedPart.FOOT), Placement.FLAGS);
            var pair = RespawnBed.loaded(world, head);
            require(pair != null && pair.equals(RespawnBed.loaded(world, foot))
                    && pair.foot().equals(foot) && pair.head().equals(head), "same pair from either half");
            world.setBlock(floor, Blocks.AIR.defaultBlockState(), Placement.FLAGS);
            require(commands.execute("horror bedsign",op)==0 && world.isEmptyBlock(dest), "no floor");
            world.setBlock(floor, Blocks.STONE.defaultBlockState(), Placement.FLAGS);
            world.setBlock(dest, Blocks.CHEST.defaultBlockState(), Placement.FLAGS);
            var chest = world.getBlockEntity(dest);
            NaturalEvents.tick(p);
            require(commands.execute("horror bedsign",op)==0 && chest!=null && world.getBlockEntity(dest)==chest
                    && EventRuntime.of(p).pacing.available(), "blocked placement preserves chest and grace");
            world.setBlock(dest, Blocks.AIR.defaultBlockState(), Placement.FLAGS);
            require(commands.execute("horror bedsign",op)==1, "self command");
            PlayerEvents.stop(p);
            var copy = (SignBlockEntity)other.level().getBlockEntity(dest);
            var text = copy.getText(FRONT);
            require(text.getMessages(false).stream().map(Component::getString).toList()
                    .equals(List.of("", "Я дома", "", "Секрет")) && text.getMessages(true).getLast().getString().isEmpty()
                    && copy.getBlockState().getValue(StandingSignBlock.ROTATION)==RotationSegment.convertToSegment(Direction.NORTH)
                    && !copy.getText(BACK).hasMessage(false) && history.messages(p.getUUID()).size()==1,
                    "real sign survives stop, faces pillow, preserves filtering and never records itself");
            require(commands.execute("horror bedsign",op)==0 && world.getBlockEntity(dest)==copy, "no overwrite");
            world.setBlock(dest, Blocks.AIR.defaultBlockState(), Placement.FLAGS);
            require(commands.execute("horror target OtherListener bedsign",op)==1
                    && ((SignBlockEntity)world.getBlockEntity(dest)).getText(FRONT).getMessages(false)
                    .getFirst().getString().equals("Назад"), "foot spawn and target's own back text");
            sign.setAllowedPlayerEditor(p.getUUID());
            sign.updateSignText(p, FRONT, List.of(FilteredText.passThrough("Ещё"), empty, empty, empty));
            world.setBlock(source, Blocks.AIR.defaultBlockState(), Placement.FLAGS);
            PlayerEvents.of(p).random = RandomSource.create(452);
            var seen = new HashSet<String>();
            for (int i=0;i<16;i++) {
                world.setBlock(dest, Blocks.AIR.defaultBlockState(), Placement.FLAGS);
                require(commands.execute("horror bedsign",op)==1, "replay after original removed");
                seen.add(((SignBlockEntity)world.getBlockEntity(dest)).getText(FRONT).getMessages(false)
                        .getFirst().getString());
            }
            require(seen.equals(java.util.Set.of("", "Ещё")), "random selection limited to own edits");
            world.setBlock(dest, Blocks.AIR.defaultBlockState(), Placement.FLAGS);
            config.set("eventWhitelist",List.of("OtherListener")).apply();
            NaturalEvents.tick(p);
            require(world.isEmptyBlock(dest), "whitelist denies automatic placement");
            config.set("eventWhitelist",List.of()).set("pacing.graceSeconds",1).apply();
            NaturalEvents.tick(p);
            require(world.getBlockState(dest).is(Blocks.OAK_SIGN) && !EventRuntime.of(p).pacing.available()
                    && EventRuntime.of(other).pacing.available(), "natural placement starts only author's grace");
            var queue = EventRuntime.of(p).graceQueue;
            for (int i=0;i<20;i++) NaturalEvents.tick(p);
            require(queue.position(BED_SIGN)==1, "existing sign holds a single deferred roll");
            world.setBlock(dest, Blocks.AIR.defaultBlockState(), Placement.FLAGS);
            for (int i=0;i<99;i++) NaturalEvents.tick(p);
            require(world.isEmptyBlock(dest), "bed sign waits for scheduled retry");
            NaturalEvents.tick(p);
            require(queue.empty() && world.getBlockState(dest).is(Blocks.OAK_SIGN), "retry rechecks site");
            System.out.println("NIGHTCHECK OK bed sign edits, filtering, two authors, safe placement, commands and natural roll");
        } finally {
            PlayerEvents.stop(p);
            PlayerEvents.stop(other);
            p.setRespawnPosition(previous, false);
            other.setRespawnPosition(second, false);
            old.forEach((pos,state) -> world.setBlock(pos,state,Placement.FLAGS));
        }
    }
}
