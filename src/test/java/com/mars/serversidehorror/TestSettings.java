package com.mars.serversidehorror;

import com.google.gson.JsonObject;
import java.util.Set;

/** A fresh complete snapshot per fixture. Mutations take effect together, only on apply(). */
public final class TestSettings implements AutoCloseable {
    private final Settings before = Settings.current();
    private final JsonObject source = new JsonObject();

    public static void operator(net.minecraft.server.level.ServerPlayer player, boolean enabled) {
        var list = player.level().getServer().getPlayerList();
        var profile = new net.minecraft.server.players.NameAndId(player.getGameProfile());
        if (enabled) list.op(profile);
        else list.deop(profile);
    }

    public TestSettings() { source.addProperty("schemaVersion", Settings.VERSION); }

    public TestSettings set(String path, Object value) {
        var obj = source;
        var keys = path.split("\\.");
        for (int i = 0; i < keys.length - 1; i++) {
            if (!obj.has(keys[i])) obj.add(keys[i], new JsonObject());
            obj = obj.getAsJsonObject(keys[i]);
        }
        obj.add(keys[keys.length-1], ConfigReader.JSON.toJsonTree(value));
        return this;
    }

    /** Exercise the real handler with every other event disabled, including related variants. */
    TestSettings isolate(EventId id) {
        for (var candidate : EventId.ALL)
            set("events." + candidate.key + ".enabled", candidate == id);
        return this;
    }

    public TestSettings only(String... natural) {
        var active = Set.of(natural);
        for (var id : EventId.ALL) {
            var root = "events." + id.key;
            if (id.automatic()) set(root + ".natural", active.contains(id.key));
        }
        return set("graceDays", -1);
    }

    public TestSettings apply() {
        Settings.install(new Settings(new ConfigReader(source)));
        return this;
    }

    @Override public void close() { Settings.install(before); }
}
