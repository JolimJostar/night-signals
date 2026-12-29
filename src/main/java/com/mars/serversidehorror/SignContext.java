package com.mars.serversidehorror;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;

import static com.mars.serversidehorror.ConfigLists.*;

/** Keep a location and its text together through the entire search. No fallback to unrelated terrain. */
record SignContext(Kind kind, BlockPos anchor, int radius, List<String> lines,
                   DoorAccess.House house, DoorAccess.Entrance entrance) {
    enum Kind { BED, HOME, LOGOUT, ENTRANCE, OPEN_ENTRANCE }

    static SignContext choose(EventRun run, Tuning.Decoration options, int min, int max, Kind requested) {
        if (!Settings.current().privacy.rememberLocations()) return null;
        var player = run.player;
        var level = player.level();
        var choices = new ArrayList<SignContext>();
        var pools = options.context();
        var profile = PlayerMemory.of(level.getServer()).get(player.getUUID());
        if (profile != null) {
            profile.bed().filter(b -> b.dimension().equals(level.dimension()) && level.isLoaded(b.pos())
                    && level.getBlockState(b.pos()).is(BlockTags.BEDS)).ifPresent(b ->
                    choices.add(new SignContext(Kind.BED, b.pos(), 3, pools.bed(), null, null)));
            profile.logout().filter(l -> l.dimension().equals(level.dimension())).ifPresent(l ->
                    choices.add(new SignContext(Kind.LOGOUT, BlockPos.containing(l.position()), 3, pools.logout(), null, null)));
        }
        boolean stock = options.entries().equals(SIGNS);
        if (requested != Kind.BED && requested != Kind.LOGOUT && (stock || !pools.home().isEmpty()))
            addHouse(run, choices, stock, pools.home(), min, max);
        choices.removeIf(c -> (requested != null && requested != c.kind) || c.lines.isEmpty()
                || !inRange(player, c.anchor, c.radius, min, max) || !level.isLoaded(c.anchor));
        // Ordinary signs remain possible even near a suitable landmark.
        if (choices.isEmpty() || (requested == null && !options.entries().isEmpty() && run.random.nextBoolean())) return null;
        return choices.get(run.random.nextInt(choices.size()));
    }

    private static void addHouse(EventRun run, List<SignContext> choices, boolean stock, List<String> custom,
                                 int min, int max) {
        var spawn = DoorAccess.personalSpawn(run.player);
        if (spawn == null || !inRange(run.player, spawn, DoorAccess.HOME_RANGE + 2, min, max)) return;
        var home = DoorAccess.house(run.player, run.scans);
        if (home == null) return;
        if (!custom.isEmpty()) choices.add(new SignContext(Kind.HOME, spawn, 6, custom, home, null));
        if (!stock) return;
        choices.add(new SignContext(Kind.HOME, spawn, 6, INDOORS, home, null));
        // One choice per message group, even when a house has a double door.
        var doors = home.entrances().stream().filter(d -> inRange(run.player, d.door(), 2, min, max)).toList();
        if (!doors.isEmpty()) {
            var door = doors.get(run.random.nextInt(doors.size()));
            choices.add(new SignContext(Kind.ENTRANCE, door.door(), 2, ENTRANCE, home, door));
        }
        var open = doors.stream().filter(DoorAccess.Entrance::open).toList();
        if (!open.isEmpty()) {
            var door = open.get(run.random.nextInt(open.size()));
            choices.add(new SignContext(Kind.OPEN_ENTRANCE, door.door(), 2, OPEN_ENTRANCE, home, door));
        }
    }

    private static boolean inRange(ServerPlayer player, BlockPos anchor, int radius, int min, int max) {
        double distance = Math.sqrt(anchor.distSqr(player.blockPosition()));
        return distance + radius >= min && distance <= max + radius;
    }

    boolean accepts(BlockPos at) {
        if (at.distSqr(anchor) > radius * radius || Math.abs(at.getY() - anchor.getY()) > 1) return false;
        return switch (kind) {
            case BED, LOGOUT -> true;
            case HOME -> house.rooms().contains(at);
            case ENTRANCE, OPEN_ENTRANCE -> entrance.beside(at);
        };
    }

    boolean valid(EventRun run, BlockPos at) {
        var level = run.player.level();
        if (!Settings.current().privacy.rememberLocations() || !level.isLoaded(anchor) || !accepts(at)) return false;
        if (kind == Kind.LOGOUT) return true;
        if (kind == Kind.BED) return level.getBlockState(anchor).is(BlockTags.BEDS);
        var current = DoorAccess.house(run.player, run.scans);
        if (current == null || !house.spawn().equals(current.spawn())) return false;
        return kind == Kind.HOME ? current.rooms().contains(at)
                : current.entrances().contains(entrance) && (kind != Kind.OPEN_ENTRANCE || entrance.open());
    }
}
