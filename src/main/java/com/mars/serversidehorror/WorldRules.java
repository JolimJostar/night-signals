package com.mars.serversidehorror;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;

import static com.mars.serversidehorror.EventId.*;

/** Worldgen can run on workers. Publish only the age snapshot, never an active ServerLevel. */
public final class WorldRules {
    private static volatile long age = Long.MIN_VALUE;
    public static void age(long ticks) { age = ticks; }
    public static void reset() { age = Long.MIN_VALUE; }

    public static boolean generate(Identifier structure, Identifier dimension) {
        return structure == null || !Constants.MOD_ID.equals(structure.getNamespace())
                || permitted(structure.getPath(), dimension.toString(), age);
    }

    public static boolean locate(ServerLevel level, String key) {
        var id = Identifier.tryParse(key);
        return id == null || !Constants.MOD_ID.equals(id.getNamespace())
                || permitted(id.getPath(), level.dimension().identifier().toString(), level.getGameTime());
    }

    static boolean permitted(String path, String dimension, long gameTime) {
        var state = Settings.current();
        if (!state.capabilities.structures()) return false;
        // Reject removed structure IDs even if an older data pack supplies them.
        if (path.startsWith("traps/") || path.startsWith("small_traps/")) return false;
        EventId id;
        if (path.equals("village_old_plains")) id = OLD_VILLAGES;
        else if (path.equals("rejoin_dungeon")) id = DUNGEON;
        else return state.enabled && state.natural;
        return EventPolicy.blocked(state, id, EventCause.NATURAL, dimension, gameTime) == null;
    }
}
