package com.mars.serversidehorror;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

import static net.minecraft.world.level.block.Blocks.*;

enum BackroomsLevel {
    LOBBY("0", "Level 0 · The Lobby", WOOL.yellow(), SMOOTH_SANDSTONE, 4),
    GARAGE("1", "Level 1 · Habitable Zone", POLISHED_ANDESITE, SMOOTH_STONE, 5),
    UTILITY("2", "Level 2 · Abandoned Utility Halls", STONE_BRICKS, TUFF_BRICKS, 5),
    STATION("3", "Level 3 · Electrical Station", DEEPSLATE_TILES, POLISHED_BASALT, 8),
    OFFICE("4", "Level 4 · Abandoned Office", WOOL.lightGray(), SMOOTH_QUARTZ, 4),
    HOTEL("5", "Level 5 · Terror Hotel", DARK_OAK_PLANKS, CUT_SANDSTONE, 8),
    BOILER("boiler", "Level 5 · Boiler Room", POLISHED_BLACKSTONE_BRICKS, DEEPSLATE_BRICKS, 12);

    final String command, title;
    final Block floor, ceiling;
    final int height;
    final ResourceKey<Level> key;

    BackroomsLevel(String command, String title, Block floor, Block ceiling, int height) {
        this.command = command;
        this.title = title;
        this.floor = floor;
        this.ceiling = ceiling;
        this.height = height;
        // Preserve the original Level 0 storage path in existing saves.
        String path = command.equals("0") ? "backrooms" : "backrooms_" + command;
        key = ResourceKey.create(Registries.DIMENSION, Identifier.fromNamespaceAndPath(Constants.MOD_ID, path));
    }

    static BackroomsLevel current(ServerLevel world) {
        return world.getChunkSource().getGenerator() instanceof BackroomsGenerator gen ? gen.level : null;
    }

    BackroomsLevel next() {
        var route = values();
        return route[(ordinal() + 1) % route.length];
    }
}
