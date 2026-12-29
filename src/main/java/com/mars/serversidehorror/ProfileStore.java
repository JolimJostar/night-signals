package com.mars.serversidehorror;

import com.google.common.collect.ImmutableMultimap;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.PropertyMap;
import com.mojang.serialization.Codec;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import java.util.*;

/** Shared name/texture storage. Keep the old save key and codec. */
final class ProfileStore extends SavedData {
    static final Codec<ProfileStore> CODEC = ExtraCodecs.AUTHLIB_GAME_PROFILE.listOf()
            .xmap(ProfileStore::new, data -> List.copyOf(data.profiles.values()));
    static final SavedDataType<ProfileStore> TYPE = ModSavedData.type(
            "watcher_skins",
            () -> new ProfileStore(List.of()), CODEC);
    private final Map<UUID,GameProfile> profiles = new HashMap<>();

    ProfileStore(List<GameProfile> stored) {
        for (var profile : stored) profiles.put(profile.id(),profile);
    }

    static ProfileStore of(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    // Keep the texture signature and last known name even after the vanilla name cache expires.
    void remember(GameProfile source) {
        var properties = ImmutableMultimap.<String,com.mojang.authlib.properties.Property>builder()
                .putAll("textures",source.properties().get("textures")).build();
        var saved = new GameProfile(source.id(),source.name(),new PropertyMap(properties));
        if (!saved.equals(profiles.put(saved.id(),saved))) setDirty();
    }

    List<String> knownNames() {
        return profiles.values().stream().map(GameProfile::name).toList();
    }

    Optional<GameProfile> known(String name) {
        return profiles.values().stream().filter(p -> p.name().equalsIgnoreCase(name)).findFirst();
    }

    Map<UUID, GameProfile> profiles() { return Collections.unmodifiableMap(profiles); }
}
