package com.mars.serversidehorror;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;

/** Explicit pools only. Never infer a place from the words, or borrow another player's history. */
record SignContext(Kind kind, BlockPos anchor, int radius, List<String> lines) {
    enum Kind { BED, HOME, LOGOUT }

    static SignContext choose(EventRun run, Tuning.Decoration options, int min, int max) {
        var pools = options.context();
        if (pools.empty() || !Settings.current().privacy.rememberLocations()) return null;
        var player = run.player;
        var level = player.level();
        var profile = PlayerMemory.of(level.getServer()).get(player.getUUID());
        if (profile == null) return null;
        var choices = new ArrayList<SignContext>();
        profile.bed().filter(b -> b.dimension().equals(level.dimension())).ifPresent(b -> {
            choices.add(new SignContext(Kind.BED, b.pos(), 3, pools.bed()));
            choices.add(new SignContext(Kind.HOME, b.pos(), 6, pools.home()));
        });
        profile.logout().filter(l -> l.dimension().equals(level.dimension())).ifPresent(l ->
                choices.add(new SignContext(Kind.LOGOUT, BlockPos.containing(l.position()), 3, pools.logout())));
        choices.removeIf(c -> c.lines.isEmpty() || !c.inRange(player, min, max) || !c.valid(player));
        // Ordinary signs remain possible even near a suitable landmark.
        if (choices.isEmpty() || !options.entries().isEmpty() && run.random.nextBoolean()) return null;
        return choices.get(run.random.nextInt(choices.size()));
    }

    private boolean inRange(ServerPlayer player, int min, int max) {
        double distance = Math.sqrt(anchor.distSqr(player.blockPosition()));
        return distance + radius >= min && distance <= max + radius;
    }

    boolean valid(ServerPlayer player) {
        var level = player.level();
        if (!Settings.current().privacy.rememberLocations() || !level.isLoaded(anchor)) return false;
        if (kind == Kind.LOGOUT) return true;
        if (!level.getBlockState(anchor).is(BlockTags.BEDS)) return false;
        if (kind == Kind.BED) return true;
        if (!sheltered(player, anchor)) return false;
        for (var dir : Direction.Plane.HORIZONTAL) {
            for (int i = 1; i <= radius; i++) {
                var check = anchor.relative(dir, i);
                if (!level.isLoaded(check)) break;
                var state = level.getBlockState(check);
                if (state.is(BlockTags.DOORS)) return true;
                if (state.isSolidRender()) break;
            }
        }
        return false;
    }

    private static boolean sheltered(ServerPlayer player, BlockPos pos) {
        // The sky light engine may still be processing a recent roof change.
        for (int y = 2; y <= 8; y++)
            if (player.level().getBlockState(pos.above(y)).isSolidRender()) return true;
        return false;
    }

    boolean accepts(ServerPlayer player, BlockPos at) {
        return at.distSqr(anchor) <= radius * radius && Math.abs(at.getY() - anchor.getY()) <= 1
                && (kind != Kind.HOME || sheltered(player, at));
    }
}
