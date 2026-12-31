package com.mars.serversidehorror;

import com.mojang.authlib.GameProfile;
import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.level.storage.LevelResource;

/** Server-thread profile lookup with a short, server-scoped directory cache. */
public final class Profiles {
    private static final Pattern JAVA_NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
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
        cachedNames = readNames(server);
        return cachedNames;
    }

    private static List<NameAndId> readNames(MinecraftServer server) {
        var directory = server.getWorldPath(LevelResource.PLAYER_DATA_DIR);
        if (!Files.isDirectory(directory)) return List.of();
        var ids = new HashSet<UUID>();
        try (var paths = Files.newDirectoryStream(directory, "*.dat")) {
            for (var path : paths) {
                UUID id = playerFileId(path);
                if (id != null && Files.isRegularFile(path)) ids.add(id);
            }
        } catch (IOException | DirectoryIteratorException failure) {
            Constants.LOG.warn("Cannot list player profiles", failure);
            return List.of();
        }

        var cache = server.services().nameToIdCache();
        var names = new ArrayList<NameAndId>(ids.size());
        for (UUID id : ids) cache.get(id).ifPresent(names::add);
        return List.copyOf(names);
    }

    static UUID playerFileId(Path path) {
        var filename = path.getFileName().toString();
        if (filename.length() != 40 || !filename.endsWith(".dat")) return null;
        try {
            return UUID.fromString(filename.substring(0, 36));
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    // Resolve optional textures off the server tick thread. Never borrow a real UUID.
    private static final Map<String, CompletableFuture<Optional<GameProfile>>> skins =
            new LinkedHashMap<>(64, 0.75f, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<String, CompletableFuture<Optional<GameProfile>>> e) {
                    return size() > 128;
                }
            };

    static GameProfile fakeProfile(MinecraftServer server, String name) {
        ServerPlayer online = server.getPlayerList().getPlayerByName(name);
        if (online != null) return new GameProfile(visualId(online.getUUID()), name, online.getGameProfile().properties());
        var privacy = Settings.current().privacy;
        if (privacy.useRememberedSkins()) {
            var past = ProfileStore.of(server).known(name);
            if (past.isPresent()) return new GameProfile(visualId(past.get().id()), name, past.get().properties());
        }
        UUID id = UUID.randomUUID();
        if (!privacy.resolveTextures() || !JAVA_NAME.matcher(name).matches()) return new GameProfile(id, name);
        var cached = skins.computeIfAbsent(name, key -> {
            var resolver = server.services().profileResolver();
            return CompletableFuture.supplyAsync(() -> resolver.fetchByName(key))
                    .exceptionally(error -> Optional.empty());
        }).getNow(Optional.empty());
        return cached.map(found -> new GameProfile(id, name, found.properties())).orElseGet(() -> new GameProfile(id, name));
    }
}
