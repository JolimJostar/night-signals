package com.mars.serversidehorror;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;

import static com.mars.serversidehorror.ConfigLists.*;

/** Keep a location and its text together through the entire search. No fallback to unrelated terrain. */
record SignContext(Kind kind, BlockPos anchor, int radius, List<String> lines,
                   DoorAccess.Entrance entrance) {
    enum Kind { BED, HOME, LOGOUT, ENTRANCE, OPEN_ENTRANCE }

    static DoorAccess.Nearest searchDoor(EventRun run, int min, int max, Kind requested) {
        if (requested == Kind.BED || requested == Kind.LOGOUT) return null;
        var options = run.id.options(Tuning.Decoration.class);
        if (!options.entries().equals(SIGNS) && options.context().home().isEmpty()) return null;
        var bed = DoorAccess.respawnBed(run.player);
        if (bed == null || !inRange(run.player, bed, DoorAccess.HOME_RANGE + 2, min, max)) return null;
        return new DoorAccess.Nearest(run.player.level(), bed);
    }

    static SignContext choose(EventRun run, int min, int max, Kind requested, DoorAccess.Entrance entrance) {
        var options = run.id.options(Tuning.Decoration.class);
        if (!Settings.current().privacy.rememberLocations()) return null;
        var player = run.player;
        var level = player.level();
        var choices = new ArrayList<SignContext>();
        var pools = options.context();
        var profile = PlayerMemory.of(level.getServer()).get(player.getUUID());
        if (profile != null) {
            profile.bed().filter(b -> b.dimension().equals(level.dimension()) && level.isLoaded(b.pos())
                    && level.getBlockState(b.pos()).is(BlockTags.BEDS)).ifPresent(b ->
                    choices.add(new SignContext(Kind.BED, b.pos(), 3, pools.bed(), null)));
            profile.logout().filter(l -> l.dimension().equals(level.dimension())).ifPresent(l ->
                    choices.add(new SignContext(Kind.LOGOUT, BlockPos.containing(l.position()), 3, pools.logout(), null)));
        }
        if (entrance != null) {
            if (!pools.home().isEmpty())
                choices.add(new SignContext(Kind.HOME, entrance.bed(), 6, pools.home(), entrance));
            if (options.entries().equals(SIGNS)) {
                choices.add(new SignContext(Kind.HOME, entrance.bed(), 6, INDOORS, entrance));
                choices.add(new SignContext(Kind.ENTRANCE, entrance.door(), 2, ENTRANCE, entrance));
                if (entrance.open())
                    choices.add(new SignContext(Kind.OPEN_ENTRANCE, entrance.door(), 2, OPEN_ENTRANCE, entrance));
            }
        }
        choices.removeIf(c -> (requested != null && requested != c.kind) || c.lines.isEmpty()
                || !inRange(player, c.anchor, c.radius, min, max) || !level.isLoaded(c.anchor));
        // Ordinary signs remain possible even near a suitable landmark.
        if (choices.isEmpty() || (requested == null && !options.entries().isEmpty() && run.random.nextBoolean())) return null;
        return choices.get(run.random.nextInt(choices.size()));
    }

    private static boolean inRange(ServerPlayer player, BlockPos anchor, int radius, int min, int max) {
        double distance = Math.sqrt(anchor.distSqr(player.blockPosition()));
        return distance + radius >= min && distance <= max + radius;
    }

    boolean accepts(BlockPos at) {
        if (at.distSqr(anchor) > radius * radius || Math.abs(at.getY() - anchor.getY()) > 1) return false;
        return switch (kind) {
            case BED, LOGOUT -> true;
            case HOME -> at.getY() == anchor.getY();
            case ENTRANCE, OPEN_ENTRANCE -> entrance.beside(at);
        };
    }

    // Only the two indoor messages and custom home texts require cover at the sign itself.
    boolean fits(ServerPlayer player, BlockPos at) {
        if (!accepts(at)) return false;
        if (kind != Kind.HOME) return true;
        for (int y = 2; y <= 8; y++)
            if (player.level().getBlockState(at.above(y)).isSolidRender()) return true;
        return false;
    }

    boolean valid(EventRun run, BlockPos at) {
        var level = run.player.level();
        if (!Settings.current().privacy.rememberLocations() || !level.isLoaded(anchor)
                || !level.isLoaded(at) || !fits(run.player, at)) return false;
        if (kind == Kind.LOGOUT) return true;
        if (kind == Kind.BED) return level.getBlockState(anchor).is(BlockTags.BEDS);
        if (!entrance.current(run.player)) return false;
        return kind != Kind.OPEN_ENTRANCE || entrance.open();
    }
}
