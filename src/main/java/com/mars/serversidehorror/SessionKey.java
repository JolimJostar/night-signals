package com.mars.serversidehorror;

import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.server.level.ServerPlayer;

/** A module owns its key. Nothing in the session container names a concrete event type. */
final class SessionKey<T extends SessionPart> {
    private final Function<ServerPlayer,T> factory;
    SessionKey(Function<ServerPlayer,T> factory) { this.factory = factory; }
    T create(ServerPlayer owner) { return factory.apply(owner); }
    T of(ServerPlayer owner) { return PlayerEvents.of(owner).part(this, true); }
    T find(ServerPlayer owner) {
        var state = PlayerEvents.find(owner);
        return state == null ? null : state.part(this, false);
    }
    void each(Consumer<T> action) {
        PlayerEvents.each(state -> {
            var part = state.part(this, false);
            if (part != null) action.accept(part);
        });
    }
}
