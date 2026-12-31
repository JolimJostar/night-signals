package com.mars.serversidehorror;

import com.mars.serversidehorror.mixin.BackroomsServerAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Util;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.storage.DerivedLevelData;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/** One server-thread owner for all six dimensions, including the hotel basement. */
public final class BackroomsVisit {
    private static final Map<MinecraftServer, BackroomsVisit> SERVERS = new IdentityHashMap<>();
    private final MinecraftServer server;
    private final VanillaBackrooms source;
    private final Set<BackroomsLevel> enabled = EnumSet.noneOf(BackroomsLevel.class);
    private final List<Trip> draining = new ArrayList<>();
    private final List<CompletableFuture<Void>> deleting = new ArrayList<>();
    private Trip active;
    final BackroomsArchive archive;
    private LobbyFragments last = LobbyFragments.EMPTY;

    private BackroomsVisit(MinecraftServer server) {
        this.server = server;
        var settings = Settings.current();
        var rule = settings.rule(EventId.BACKROOMS);
        boolean allow = settings.enabled && settings.family(EventId.Family.TRAVEL)
                && settings.capabilities.travel() && rule.enabled()
                && (settings.manual && rule.manual() || settings.natural && rule.natural());
        source = allow ? VanillaBackrooms.load() : null;
        if (source != null) for (var area : BackroomsLevel.values())
            if (((Tuning.Travel)rule.tuning()).levels().contains(area.number) && server.getLevel(area.key) == null)
                enabled.add(area);
        archive = available(BackroomsLevel.LOBBY) ?
                server.overworld().getDataStorage().computeIfAbsent(BackroomsArchive.TYPE) : null;
    }

    public static void start(MinecraftServer server) {
        SERVERS.put(server, new BackroomsVisit(server));
    }

    static BackroomsVisit of(MinecraftServer server) { return SERVERS.get(server); }
    boolean available(BackroomsLevel area) { return enabled.contains(area); }

    private Map<ResourceKey<Level>, ServerLevel> levels() {
        return ((BackroomsServerAccess) server).nightSignalsLevels();
    }

    ServerLevel open(BackroomsLevel area, UUID opener) {
        if (!available(area)) return null;
        try {
            // The last exit and another player's entry may happen within the same tick.
            if (active != null && active.entered && !active.occupied()) retire();
            if (active == null) {
                active = new Trip(server,archive,opener,last);
                last = active.fragments;
            }
            var world = active.worlds.get(area);
            if (world != null) return world;
            if (server.getLevel(area.key) != null) return null;
            world = new MazeLevel(server, active, area, source);
            active.worlds.put(area, world);
            levels().put(area.key, world);
            return world;
        } catch (IOException e) {
            Constants.LOG.error("Could not create temporary Backrooms storage", e);
            return null;
        }
    }

    static final class MazeLevel extends ServerLevel {
        final Trip trip;
        MazeLevel(MinecraftServer server, Trip trip, BackroomsLevel area, VanillaBackrooms source) {
            super(server, Util.backgroundExecutor(), trip.storage,
                    new DerivedLevelData(server.getWorldData(), server.getWorldData().overworldData()),
                    area.key, new LevelStem(server.registryAccess().lookupOrThrow(Registries.DIMENSION_TYPE)
                    .getOrThrow(BuiltinDimensionTypes.OVERWORLD),
                    new BackroomsGenerator(server.registryAccess(), trip.seed, area, source, trip.fragments)),
                    false, BiomeManager.obfuscateSeed(trip.seed), List.of(), false);
            this.trip = trip;
            getWorldBorder().setAbsoluteMaxSize(server.getAbsoluteMaxWorldSize());
            server.getPlayerList().addWorldborderListener(this);
        }

        @Override public long getSeed() { return trip == null ? super.getSeed() : trip.seed; }
    }

    static final class Trip {
        final long seed = ThreadLocalRandom.current().nextLong();
        final Map<BackroomsLevel, MazeLevel> worlds = new EnumMap<>(BackroomsLevel.class);
        final Map<UUID,MazeClock> clocks = new HashMap<>();
        final BedRoom rooms = new BedRoom();
        final LobbyFragments fragments;
        boolean entered;
        final Path path;
        final LevelStorageSource.LevelStorageAccess storage;

        Trip(MinecraftServer server, BackroomsArchive archive, UUID opener, LobbyFragments last) throws IOException {
            fragments = archive==null ? LobbyFragments.EMPTY : archive.draw(opener,seed,last);
            // Create a new, exclusive root. Never open or delete a saved dimension or a previous visit.
            var root = server.getWorldPath(LevelResource.ROOT).toRealPath().resolve("night-signals-visits");
            Files.createDirectories(root);
            if (Files.isSymbolicLink(root)) throw new IOException("Unsafe visit root");
            path = Files.createTempDirectory(root, "visit-");
            storage = LevelStorageSource.createDefault(root).createAccess(path.getFileName().toString());
            if (!Files.isSameFile(path, storage.getLevelPath(LevelResource.ROOT))) {
                storage.safeClose();
                throw new IOException("Unexpected visit storage path");
            }
        }

        boolean occupied() {
            return worlds.values().stream().anyMatch(world -> !world.players().isEmpty());
        }

        // Let outstanding chunk tasks settle without retaining an empty visit in the server map.
        boolean drain() {
            var it = worlds.values().iterator();
            while (it.hasNext()) {
                var world = it.next();
                var chunks = world.getChunkSource();
                chunks.deactivateTicketsOnClosing();
                chunks.tick(() -> true, false);
                for (int i=0; i<128 && chunks.pollTask(); i++) { }
                if (chunks.chunkMap.hasWork()) continue;
                try {
                    world.close();
                    it.remove();
                } catch (IOException e) {
                    Constants.LOG.error("Failed to close a temporary Backrooms level", e);
                    return false;
                }
            }
            return worlds.isEmpty();
        }

        void delete() {
            try {
                if (Files.isSymbolicLink(path) || !Files.isSameFile(path, storage.getLevelPath(LevelResource.ROOT)))
                    throw new IOException("Visit root changed");
                storage.deleteLevel();
            } catch (IOException e) {
                Constants.LOG.error("Could not discard temporary Backrooms visit {}", path, e);
            } finally {
                storage.safeClose();
            }
        }
    }

    private void retire() {
        active.worlds.forEach((area, world) -> levels().remove(area.key, world));
        draining.add(active);
        active = null;
    }

    public static void tick(MinecraftServer server) {
        var owner = of(server);
        if (owner == null) return;
        if (owner.active != null && !owner.active.occupied()) owner.retire();
        owner.deleting.removeIf(CompletableFuture::isDone);
        owner.draining.removeIf(trip -> {
            if (!trip.drain()) return false;
            // Only file I/O after every world has closed. Windows may still be releasing region
            // handles, and vanilla retries deletion with a sleep that must not block a server tick.
            owner.deleting.add(CompletableFuture.runAsync(trip::delete,
                    CompletableFuture.delayedExecutor(250, TimeUnit.MILLISECONDS)));
            return true;
        });
    }

    // Vanilla has closed the still-registered levels by this point.
    public static void stop(MinecraftServer server) {
        var owner = SERVERS.remove(server);
        if (owner == null) return;
        owner.deleting.forEach(CompletableFuture::join);
        if (owner.active != null) owner.active.delete();
        for (var trip : owner.draining) {
            for (var world : trip.worlds.values()) {
                try { world.close(); }
                catch (IOException e) { Constants.LOG.error("Error closing temporary Backrooms", e); }
            }
            trip.delete();
        }
    }

    public static final String RETURN = "serversidehorror.backrooms_return";

    // Offline players cannot be loaded into a future maze that happens to have the same ID.
    public static void saveOutside(ServerPlayer p, ValueOutput out) {
        if (!(p.level() instanceof MazeLevel)) return;
        var server = p.level().getServer();
        var data = server.overworld().getDataStorage().computeIfAbsent(BackroomsReturns.TYPE);
        var origin = data.get(p);
        var spawn = server.getRespawnData();
        boolean useOrigin = origin != null && !Backrooms.awaitingRespawn(p)
                && origin.dimension() == Level.OVERWORLD;
        out.putString("Dimension", Level.OVERWORLD.identifier().toString());
        out.putBoolean(RETURN,true);
        out.store("Pos", Vec3.CODEC, useOrigin ? origin.pos() : Vec3.atBottomCenterOf(spawn.pos()));
        out.store("Motion", Vec3.CODEC, Vec3.ZERO);
        out.putFloat("fall_distance", 0);
        out.discard("RootVehicle");
    }

    public static void joined(ServerPlayer player) {
        if (!player.removeTag(RETURN)) return;
        var data = player.level().getServer().overworld().getDataStorage().computeIfAbsent(BackroomsReturns.TYPE);
        var saved = data.get(player);
        if (Backrooms.awaitingRespawn(player) || saved == null || saved.dimension()!=Level.OVERWORLD
                || !TravelSafety.clear(player.level(),player.position(),player.getAbilities().flying)) {
            Backrooms.respawn(player);
            player.removeTag(Backrooms.RESCUE);
        }
        data.set(player,null);
    }
}
