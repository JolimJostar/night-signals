package com.mars.serversidehorror;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.Vec3;
import net.minecraft.resources.ResourceKey;

/** Per-world observations of real players. No live player, level or chunk is retained. */
public final class PlayerMemory extends SavedData {
    private static final int MAX_LINES = 50;
    private static final int HOURS = 7 * 24;

    record Logout(ResourceKey<Level> dimension, Vec3 position, float yaw, float pitch) {
        static final Codec<Logout> CODEC = RecordCodecBuilder.create(i -> i.group(
                Level.RESOURCE_KEY_CODEC.fieldOf("dimension").forGetter(Logout::dimension),
                Vec3.CODEC.fieldOf("position").forGetter(Logout::position),
                Codec.FLOAT.fieldOf("yaw").forGetter(Logout::yaw),
                Codec.FLOAT.fieldOf("pitch").forGetter(Logout::pitch)
        ).apply(i, Logout::new));
    }

    static final class Profile {
        private static final Codec<Profile> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.listOf().optionalFieldOf("messages", List.of()).forGetter(p -> p.lines),
                Codec.INT.optionalFieldOf("shared_count", 0).forGetter(p -> p.sharedCount),
                GlobalPos.CODEC.optionalFieldOf("bed").forGetter(p -> p.bed),
                ServerPlayer.RespawnConfig.CODEC.optionalFieldOf("respawn").forGetter(p -> p.respawn),
                Logout.CODEC.optionalFieldOf("logout").forGetter(p -> p.logout),
                Codec.INT_STREAM.fieldOf("joins").forGetter(p -> Arrays.stream(p.joins)),
                Codec.LONG.fieldOf("sessions").forGetter(p -> p.sessions),
                Codec.LONG.fieldOf("seconds").forGetter(p -> p.seconds),
                Codec.LONG.optionalFieldOf("disconnected_at", 0L).forGetter(p -> p.disconnectedAt)
        ).apply(i, Profile::new));

        private final List<String> lines;
        // Only this suffix came through the live chat hook since learning was introduced.
        private int sharedCount;
        private Optional<GlobalPos> bed;
        private Optional<ServerPlayer.RespawnConfig> respawn;
        private Optional<Logout> logout;
        private final int[] joins;
        private long sessions, seconds;
        long disconnectedAt;
        // Monotonic process time is meaningful only during this connection, including across respawns.
        private Long connectedAt;

        private Profile(List<String> lines, int sharedCount, Optional<GlobalPos> bed, Optional<ServerPlayer.RespawnConfig> respawn,
                        Optional<Logout> logout, IntStream joins, long sessions, long seconds, long disconnectedAt) {
            this.lines = new ArrayList<>(lines.subList(Math.max(0, lines.size() - MAX_LINES), lines.size()));
            this.sharedCount = Math.clamp(sharedCount, 0, this.lines.size());
            this.bed = bed;
            this.respawn = respawn;
            this.logout = logout;
            this.joins = Arrays.copyOf(joins.limit(HOURS).toArray(), HOURS);
            this.sessions = sessions;
            this.seconds = seconds;
            this.disconnectedAt = disconnectedAt;
        }

        private Profile() {
            this(List.of(), 0, Optional.empty(), Optional.empty(), Optional.empty(), IntStream.empty(), 0, 0, 0);
        }

        Optional<GlobalPos> bed() { return bed; }
        Optional<ServerPlayer.RespawnConfig> respawn() { return respawn; }
        Optional<Logout> logout() { return logout; }
        int joinsAt(LocalDateTime time) { return joins[slot(time)]; }
        long completedSessions() { return sessions; }
        long averageSeconds() { return sessions == 0 ? 0 : seconds / sessions; }
    }

    static final SavedDataType<PlayerMemory> TYPE = ModSavedData.type("player_memory", PlayerMemory::new,
            Codec.unboundedMap(UUIDUtil.STRING_CODEC, Profile.CODEC).xmap(PlayerMemory::new, data -> data.players));
    private final Map<UUID, Profile> players;
    private SharedChat shared;
    private int indexedLimit;

    PlayerMemory() { this(Map.of()); }
    private PlayerMemory(Map<UUID, Profile> saved) { players = new HashMap<>(saved); }

    static PlayerMemory of(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    Profile get(UUID id) { return players.get(id); }

    private Profile edit(UUID id) {
        setDirty();
        return players.computeIfAbsent(id, ignored -> new Profile());
    }

    private static int slot(LocalDateTime time) {
        return (time.getDayOfWeek().getValue() - 1) * 24 + time.getHour();
    }

    public static void join(ServerPlayer player) {
        var settings = Settings.current();
        if (!settings.enabled) return;
        if (settings.privacy.rememberLogins())
            of(player.level().getServer()).login(player.getUUID(), LocalDateTime.now(), System.nanoTime());
        respawnChanged(player);
    }

    void login(UUID id, LocalDateTime time, long now) {
        var profile = edit(id);
        int index = slot(time);
        if (profile.joins[index] < Integer.MAX_VALUE) profile.joins[index]++;
        profile.connectedAt = now;
    }

    // Consume once even if another login effect takes priority. Never infer absence from world ticks.
    static boolean consumeAbsence(ServerPlayer player, long now) {
        var settings = Settings.current();
        if (!settings.enabled || !settings.privacy.rememberLogins()) return false;
        var memory = of(player.level().getServer());
        var profile = memory.get(player.getUUID());
        if (profile == null || profile.disconnectedAt <= 0) return false;
        long left = profile.disconnectedAt;
        profile.disconnectedAt = 0;
        memory.setDirty();
        return now >= left && now - left >= TimeUnit.HOURS.toMillis(1);
    }

    public static void leave(ServerPlayer player) {
        var settings = Settings.current();
        if (!settings.enabled) return;
        if (settings.privacy.rememberLogins()) {
            var memory = of(player.level().getServer());
            memory.finishSession(player.getUUID(), System.nanoTime());
            memory.edit(player.getUUID()).disconnectedAt = System.currentTimeMillis();
        }
        if (settings.privacy.rememberLocations()) {
            respawnChanged(player);
            of(player.level().getServer()).edit(player.getUUID()).logout = Optional.of(
                    new Logout(player.level().dimension(), player.position(), player.getYRot(), player.getXRot()));
        }
    }

    void finishSession(UUID id, long now) {
        var profile = get(id);
        if (profile == null || profile.connectedAt == null) return;
        profile.seconds += TimeUnit.NANOSECONDS.toSeconds(Math.max(0, now - profile.connectedAt));
        profile.sessions++;
        profile.connectedAt = null;
        setDirty();
    }

    public static void respawnChanged(ServerPlayer player) {
        var settings = Settings.current();
        if (!settings.enabled || !settings.privacy.rememberLocations()) return;
        var server = player.level().getServer();
        var profile = of(server).edit(player.getUUID());
        var config = player.getRespawnConfig();
        profile.respawn = Optional.ofNullable(config);
        // Keep the last verified bed separately when an anchor or /spawnpoint takes over.
        if (config == null || config.forced()) return;
        var point = config.respawnData();
        var level = server.getLevel(point.dimension());
        if (level != null && level.isLoaded(point.pos()) && level.getBlockState(point.pos()).is(BlockTags.BEDS))
            profile.bed = Optional.of(point.globalPos());
    }

    private static int limit() { return Math.min(MAX_LINES, Settings.current().privacy.historyLimit()); }

    public static boolean historyEnabled() {
        var settings = Settings.current();
        if (!settings.enabled || !settings.privacy.recordChat()) return false;
        String override = System.getProperty("nightsignals.disableChatHistory");
        return override == null || "false".equalsIgnoreCase(override);
    }

    public static boolean publicChat(ServerPlayer sender, PlayerChatMessage message, ChatType.Bound type) {
        if (!Settings.current().enabled || !type.chatType().is(ChatType.CHAT) || type.targetName().isPresent()
                || message.isSystem() || !message.sender().equals(sender.getUUID()) || !message.filterMask().isEmpty()) return false;
        String line = message.signedContent();
        if (line.isBlank() || line.stripLeading().startsWith("/") || line.length() > 256) return false;
        if (historyEnabled()) of(sender.level().getServer()).append(sender.getUUID(), line);
        return true;
    }

    void append(UUID id, String line) {
        var profile = edit(id);
        var lines = profile.lines;
        int max = limit();
        if (indexedLimit != max) shared = null;
        if (shared != null) {
            if (profile.sharedCount >= max) shared.remove(lines.get(lines.size() - max));
            shared.add(line);
        }
        lines.add(line);
        if (lines.size() > max) lines.subList(0, lines.size() - max).clear();
        profile.sharedCount = Math.min(max, profile.sharedCount + 1);
    }

    // Rebuild once after loading or changing the retention limit. New messages update the index in place.
    SharedChat shared() {
        int max = limit();
        if (shared == null || indexedLimit != max) {
            indexedLimit = max;
            shared = new SharedChat();
            for (var profile : players.values()) {
                int end = profile.lines.size();
                for (int i = end - Math.min(max, profile.sharedCount); i < end; i++)
                    shared.add(profile.lines.get(i));
            }
        }
        return shared;
    }

    List<String> messages(UUID id) {
        var profile = get(id);
        if (profile == null) return List.of();
        var lines = profile.lines;
        return List.copyOf(lines.subList(Math.max(0, lines.size() - limit()), lines.size()));
    }

    static void clearMessages(MinecraftServer server) {
        var memory = server.overworld().getDataStorage().get(TYPE);
        if (memory == null) return;
        for (var profile : memory.players.values()) {
            profile.lines.clear();
            profile.sharedCount = 0;
        }
        memory.shared = null;
        memory.setDirty();
    }
}
