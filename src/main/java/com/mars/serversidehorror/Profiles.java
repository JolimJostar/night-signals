package com.mars.serversidehorror;

import com.mojang.authlib.GameProfile;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.level.storage.LevelResource;

/** Server-thread profile lookup with a short, server-scoped directory cache. */
public final class Profiles {
    private static MinecraftServer cachedServer;
    private static List<NameAndId> cachedNames = List.of();
    private static long refresh;

    static void reset() {
        cachedServer = null;
        cachedNames = List.of();
        refresh = 0;
        skins.clear();
    }

    // Vanilla Java 26.3 picks one of 18 default skins via floorMod(uuid.hashCode(),18).
    // Preserve that choice while never reusing the source UUID.
    static UUID visualId(UUID source) {
        UUID id;
        do { id = UUID.randomUUID(); }
        while (id.equals(source) || Math.floorMod(id.hashCode(),18)!=Math.floorMod(source.hashCode(),18));
        return id;
    }

    public static List<String> getSeenPlayers(MinecraftServer server) {

        return seenProfiles(server).stream().map(NameAndId::name)
                .collect(Collectors.toCollection(ArrayList::new));
    }

    public static void rememberSkin(ServerPlayer player) {
        refresh = 0;
        if (Settings.current().enabled && Settings.current().privacy.rememberSkins())
            ProfileStore.of(player.level().getServer()).remember(player.getGameProfile());
    }

    static List<NameAndId> seenProfiles(MinecraftServer server) {
        if (!Settings.current().privacy.readPlayerFiles()) return List.of();
        long now = server.overworld().getGameTime();
        if (server == cachedServer && now < refresh) return cachedNames;
        cachedServer = server;
        refresh = now + 1200;
        cachedNames = List.copyOf(readNames(server));
        return cachedNames;
    }

    private static List<NameAndId> readNames(MinecraftServer server) {
        var names = new ArrayList<NameAndId>();
        Path playerData = server.getWorldPath(LevelResource.PLAYER_DATA_DIR);
        if (!Files.isDirectory(playerData)) return names;

        var cache = server.services().nameToIdCache();
        Set<UUID> uuids;

        try (Stream<Path> paths = Files.list(playerData)) {
            uuids =  paths
                    .filter(p -> p.getFileName().toString().endsWith(".dat"))
                    .map(p -> p.getFileName().toString().replace(".dat", ""))
                    .map(uuidStr -> {
                        try { return UUID.fromString(uuidStr); }
                        catch (IllegalArgumentException e) { return null; }
                    })
                    .filter(Objects::nonNull)
                    .collect(Collectors.toUnmodifiableSet());
        }
        catch (IOException e){
            Constants.LOG.warn("Cannot list player profiles", e);
            return List.of();
        }

        for(UUID uuid : uuids){
            var opt = cache.get(uuid);
            opt.ifPresent(names::add);
        }

        return names;
    }

    // Resolve optional textures off the server tick thread. Never borrow a real UUID.
    private static final Map<String, java.util.concurrent.CompletableFuture<Optional<GameProfile>>> skins =
            new LinkedHashMap<>(64, 0.75f, true) {
                protected boolean removeEldestEntry(Map.Entry<String, java.util.concurrent.CompletableFuture<Optional<GameProfile>>> e) {
                    return size() > 128;
                }
            };

    static GameProfile fakeProfile(MinecraftServer server, String name) {
        UUID id = UUID.randomUUID();
        ServerPlayer online = server.getPlayerList().getPlayerByName(name);
        if (online != null) return new GameProfile(visualId(online.getUUID()), name, online.getGameProfile().properties());
        if (Settings.current().privacy.useRememberedSkins()) {
            var past = ProfileStore.of(server).known(name);
            if (past.isPresent()) return new GameProfile(visualId(past.get().id()), name, past.get().properties());
        }
        if (!Settings.current().privacy.resolveTextures() || !name.matches("[A-Za-z0-9_]{1,16}")) return new GameProfile(id, name);
        var cached = skins.computeIfAbsent(name, key -> java.util.concurrent.CompletableFuture
                .supplyAsync(() -> server.services().profileResolver().fetchByName(key))
                .exceptionally(error -> Optional.empty())).getNow(Optional.empty());
        return cached.map(found -> new GameProfile(id, name, found.properties())).orElseGet(() -> new GameProfile(id, name));
    }

}
