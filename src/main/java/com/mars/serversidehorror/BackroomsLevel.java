package com.mars.serversidehorror;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

enum BackroomsLevel {
    // The garage, utility and office templates have a solid block at the upstream
    // nominal spawn height. Stand on its top at the same X/Z, never inside it.
    LOBBY(0, "Tutorial Level", 24, 2, 24),
    GARAGE(1, "Habitable Zone", 28.5, 15, 23.5),
    UTILITY(2, "Abandoned Utility Halls", 17.5, 3, 26.5),
    STATION(3, "Electrical Station", 24, 2, 24),
    OFFICE(4, "Abandoned Office", 30, 2, 11),
    HOTEL(5, "Terror Hotel", 24, 2, 24);

    final int number;
    final String command, title;
    final Vec3 start;
    final ResourceKey<Level> key;

    BackroomsLevel(int number, String title, double x, double y, double z) {
        this.number = number;
        this.command = Integer.toString(number);
        this.title = "Level " + number + " · " + title;
        this.start = new Vec3(x,y,z);
        this.key = ResourceKey.create(Registries.DIMENSION,
                Identifier.fromNamespaceAndPath(Constants.MOD_ID, "vanilla_backrooms/level_" + number));
    }

    static BackroomsLevel current(ServerLevel world) {
        return world.getChunkSource().getGenerator() instanceof BackroomsGenerator gen ? gen.level : null;
    }

    // The 0.1.2 ClipChance table in its iteration order. Its zero-based draw
    // accepts equality after subtraction, giving the first entry one extra roll.
    private static final int OUTSIDE = -1;
    private record Route(int destination, int weight) {}
    private static final Route[][] EXITS = {
            {new Route(1,100), new Route(2,5)},
            {new Route(2,1)},
            {new Route(1,5), new Route(0,5), new Route(3,200), new Route(4,10)},
            {new Route(4,1)},
            {new Route(5,200), new Route(3,5)},
            {new Route(1,4), new Route(0,2), new Route(3,16), new Route(2,8), new Route(4,32), new Route(OUTSIDE,200)}
    };

    int exit(net.minecraft.util.RandomSource random, java.util.List<Integer> enabled) {
        var routes = EXITS[number];
        int total = 0;
        for (var route : routes)
            if (route.destination == OUTSIDE || enabled.contains(route.destination)) total += route.weight;
        if (total == 0) return OUTSIDE;
        int roll = random.nextInt(total);
        for (var route : routes) {
            if (route.destination != OUTSIDE && !enabled.contains(route.destination)) continue;
            roll -= route.weight;
            if (roll <= 0) return route.destination;
        }
        throw new IllegalStateException("Invalid Backrooms exit weights");
    }

    BackroomsLevel next() {
        var route = values();
        return route[(ordinal() + 1) % route.length];
    }
}
