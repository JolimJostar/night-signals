package com.mars.serversidehorror;

import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SkullBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.level.block.entity.SkullBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import static com.mars.serversidehorror.CommonClass.*;
import static com.mars.serversidehorror.EventId.*;

/** Common placement rules. Each source owns its content and any outstanding floor search. */
final class Decorations extends TerrainJob {
    private static final Map<EventId,SessionKey<Decorations>> KEYS = Map.of(
            SIGN, new SessionKey<>(Decorations::new), HEAD, new SessionKey<>(Decorations::new),
            RANDOM_HEAD, new SessionKey<>(Decorations::new));
    private final ServerPlayer player;
    private final ServerLevel level;
    private BlockPos center, chosen;
    private String text;
    private int minSquared, seen;

    private Decorations(ServerPlayer player) {
        this.player = player;
        level = player.level();
    }

    static boolean request(EventRun run) { return request(run, null); }

    static boolean request(EventRun run, String name) {
        var options = run.id.options(Tuning.Decoration.class);
        if (run.cause != EventCause.MANUAL) {
            var range = options.radius();
            return search(run, name, range.min(), range.max());
        }
        String content = content(run, name);
        if (content == null) return run.fail("No usable decoration content.");
        var player = run.player;
        var center = player.blockPosition().relative(player.getDirection(), options.manualDistance());
        for (var at : BlockPos.withinBoxByManhattanDistance(center, 3, 2, 3)) {
            if (at.distSqr(player.blockPosition()) < 4 || !canPlace(player.level(), at)) continue;
            int rotation = Math.floorMod(Math.round(player.getYRot() / 22.5f) + 8, 16);
            if (place(run, at.immutable(), content, rotation)) return run.success(Text.pick("Placed at ", "Размещено в точке ") + at.toShortString());
        }
        return run.fail("No clear floor nearby.");
    }

    static boolean search(EventRun run, String name, int min, int max) {
        if (!ScanBudget.radius(min, max)) return run.fail("Invalid decoration radius.");
        String content = content(run, name);
        if (content == null) return run.fail("No usable decoration content.");
        var job = KEYS.get(run.id).of(run.player);
        if (job.run != null) return run.fail("Decoration search already running.");
        job.text = content;
        job.minSquared = min * min;
        job.center = run.player.getOnPos().immutable();
        job.chosen = null;
        job.seen = 0;
        // Search supports, so wholly empty sections can be skipped.
        job.begin(run, new BlockSearch(job.level, job.center.below(), max, max, s -> !s.isAir()));
        run.queue();
        return run.success("Searching for a concealed floor.");
    }

    private static String content(EventRun run, String requested) {
        if (run.id == SELF_HEAD) requested = run.player.getScoreboardName();
        if (requested == null) {
            List<String> entries = run.id == RANDOM_HEAD ? Profiles.getSeenPlayers(run.player.level().getServer())
                    : run.id.options(Tuning.Decoration.class).entries();
            if (entries.isEmpty()) return null;
            requested = entries.get(run.random.nextInt(entries.size()));
        }
        if (run.id == SIGN) return requested;
        return requested.length() <= 16 && requested.matches("[.]?[A-Za-z0-9_]+") ? requested : null;
    }

    private static boolean canPlace(ServerLevel level, BlockPos pos) {
        var below = pos.below();
        return level.isInWorldBounds(pos) && level.getWorldBorder().isWithinBounds(pos) && level.isLoaded(pos)
                && level.isEmptyBlock(pos) && level.getFluidState(pos).isEmpty()
                && level.getBlockState(below).isFaceSturdy(level, below, Direction.UP);
    }

    private boolean consider(BlockPos support, BlockState state) {
        var pos = support.above();
        if (pos.distSqr(center) >= minSquared && canPlace(level, pos) && !run.scans.visible(player, pos)
                && run.random.nextInt(++seen) == 0) chosen = pos.immutable();
        return true;
    }

    @Override void advance() {
        if (!search.advance(run.scans, 1, this::consider)) return;
        if (chosen != null && canPlace(level, chosen) && !canSeeBlock(player, chosen)
                && place(run, chosen, text, run.random.nextInt(16))) run.complete();
        else run.cancel("No concealed floor available.");
    }

    private static boolean place(EventRun run, BlockPos pos, String text, int rotation) {
        var level = run.player.level();
        boolean sign = run.id == SIGN;
        var state = sign ? Blocks.OAK_SIGN.defaultBlockState().setValue(StandingSignBlock.ROTATION, rotation)
                : Blocks.PLAYER_HEAD.defaultBlockState().setValue(SkullBlock.ROTATION, rotation);
        // Choose and validate content before the first write, including the old operator paths.
        var previous = level.getBlockState(pos);
        if (!previous.isAir() || !level.setBlock(pos, state, Placement.FLAGS)) return false;
        if (sign && level.getBlockEntity(pos) instanceof SignBlockEntity entity) {
            if (ConfigLists.SIGNS.equals(run.id.options(Tuning.Decoration.class).entries())) text = Text.tr(text);
            var lines = text.split("\\R", 5);
            var front = entity.getText(SignTextSlot.FRONT).asMutable();
            for (int i = 0; i < 4; i++) front.setLine(i, Component.literal(i < lines.length ? lines[i] : ""));
            entity.setText(front.asImmutable(), SignTextSlot.FRONT);
            entity.setChanged();
            level.sendBlockUpdated(pos, entity.getBlockState(), entity.getBlockState(), 3);
            return true;
        }
        if (!sign && level.getBlockEntity(pos) instanceof SkullBlockEntity entity) {
            var stack = new ItemStack(Items.PLAYER_HEAD);
            stack.set(DataComponents.PROFILE, ResolvableProfile.createUnresolved(text));
            entity.applyComponentsFromItemStack(stack);
            entity.setChanged();
            return true;
        }
        if (level.getBlockState(pos) == state) level.setBlock(pos, previous, Placement.FLAGS);
        return false;
    }
}
