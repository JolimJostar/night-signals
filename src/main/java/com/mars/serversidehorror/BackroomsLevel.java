package com.mars.serversidehorror;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

enum BackroomsLevel {
    LOBBY(0, "Tutorial Level", 24, 2, 24),
    GARAGE(1, "Habitable Zone", 28.5, 14, 23.5),
    UTILITY(2, "Abandoned Utility Halls", 17.5, 2, 26.5),
    STATION(3, "Electrical Station", 24, 2, 24),
    OFFICE(4, "Abandoned Office", 30, 1, 11),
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

    BackroomsLevel next() {
        var route = values();
        return route[(ordinal() + 1) % route.length];
    }
}
