package com.mars.serversidehorror;

import com.mojang.authlib.GameProfile;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.FilterMask;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelData;
import static com.mars.serversidehorror.SettingsCheck.require;

public final class PlayerMemoryCheck {
    private static void checkLearning(TestSettings config, UUID id, UUID second) {
        var random = net.minecraft.util.RandomSource.create(10);
        var greeting = SharedChat.Kind.GREETING;
        var memory = new PlayerMemory();
        memory.append(id, "привет");
        var codec = PlayerMemory.TYPE.codec();
        var ops = com.mojang.serialization.JsonOps.INSTANCE;
        var old = codec.encodeStart(ops, memory).getOrThrow().getAsJsonObject();
        old.getAsJsonObject(id.toString()).remove("shared_count");
        memory = codec.parse(ops, old).getOrThrow();
        require(memory.messages(id).equals(List.of("привет"))
                && memory.shared().pick(greeting, true, 0, random) == null, "older history is never backfilled");
        memory.append(id, "здарооова");
        memory = codec.parse(ops, codec.encodeStart(ops, memory).getOrThrow()).getOrThrow();
        require("здарооова".equals(memory.shared().pick(greeting, false, 0, random)),
                "newly recorded chat survives reopening");
        memory.append(second, "здарооова");
        config.set("privacy.historyLimit", 1).apply();
        memory.append(id, "other");
        require("здарооова".equals(memory.shared().pick(greeting, false, 0, random)),
                "same phrase from another player survives eviction");
        memory.append(second, "other");
        require(memory.shared().pick(greeting, false, 0, random) == null, "last copy expires");
        config.set("privacy.historyLimit", 50).apply();
        require(memory.shared().pick(greeting, false, 0, random) == null, "no expired copies after expanding limit");
        for (String text : List.of("xaero-waypoint:house:10:12:15", "/msg me hi", "где база 100 70?",
                "где пароль?", "https://example.org?", "ладно я походу спать", "под кроватью", "привет\nвсем"))
            require(SharedChat.classify(text) == null, "ineligible for shared chat " + text);
        require(SharedChat.classify("you guys here?") == SharedChat.Kind.QUESTION
                && SharedChat.classify("everyone sleep pls") == SharedChat.Kind.SLEEP
                && SharedChat.classify("када успели") == SharedChat.Kind.QUESTION, "bilingual category checks");
        var shared = new SharedChat();
        shared.add("Всем привет!");
        shared.add("Hello everyone");
        shared.add("WOW!");
        var original = Text.language();
        try {
            Text.install(Text.parse("{\"language\":\"ru\"}"));
            require("Всем привет!".equals(shared.pick(greeting, true, 0, random))
                    && shared.pick(greeting, false, 0, random) == null, "Russian group audience");
            Text.install(Text.parse("{\"language\":\"en\"}"));
            require("Hello everyone".equals(shared.pick(greeting, true, 0, random))
                    && shared.pick(greeting, false, 0, random) == null, "English group audience");
            require(shared.pick(SharedChat.Kind.REACTION, false, SharedChat.fingerprint(" wow! "), random) == null
                    && "WOW!".equals(shared.pick(SharedChat.Kind.REACTION, false, 0, random)), "do not echo a trigger");
        } finally {
            Text.install(original);
        }
    }

    public static void run(ServerPlayer other, BlockPos pos) {
        var level = other.level();
        var server = level.getServer();
        var list = server.getPlayerList();
        var store = level.getDataStorage();
        var before = PlayerMemory.of(server);
        var memory = new PlayerMemory();
        var id = UUID.randomUUID();
        var profile = new GameProfile(id, "MemoryProbe");
        var player = new ServerPlayer(server, level, profile, ClientInformation.createDefault());
        player.snapTo(pos, 0, 0);
        var old = level.getBlockState(pos);
        var connection = new Connection(PacketFlow.SERVERBOUND) {
            @Override public <T extends PacketListener> void setupInboundProtocol(ProtocolInfo<T> info, T listener) {}
            @Override public String getLoggableAddress(boolean log) { return "fixture"; }
        };
        try (var config = new TestSettings()) {
            store.set(PlayerMemory.TYPE, memory);
            config.only().set("privacy.rememberSkins", false).apply();
            checkLearning(config, id, other.getUUID());
            list.placeNewPlayer(connection, player, CommonListenerCookie.createInitial(profile, false));
            var record = memory.get(id);
            require(record != null && record.logout().isEmpty(), "real join initializes memory without logout");
            var type = ChatType.bind(ChatType.CHAT, player);
            var line = PlayerChatMessage.unsigned(id, "repeat");
            list.broadcastChatMessage(line, player, type);
            require(memory.messages(id).equals(List.of("repeat")),
                    "record ordinary public chat by default");
            PlayerMemory.clearMessages(server);
            config.set("privacy.recordChat", false).apply();
            list.broadcastChatMessage(line, player, type);
            require(memory.messages(id).isEmpty(), "explicit opt-out prevents recording");
            config.set("privacy.recordChat", true).set("privacy.historyLimit", 50).apply();
            list.broadcastChatMessage(line, player.createCommandSourceStack(), type);
            list.broadcastChatMessage(line, player, ChatType.bind(ChatType.MSG_COMMAND_INCOMING, player));
            list.broadcastChatMessage(line, player, ChatType.bind(ChatType.TEAM_MSG_COMMAND_OUTGOING, player));
            list.broadcastChatMessage(line.filter(FilterMask.FULLY_FILTERED), player, type);
            var mask = new FilterMask(6);
            mask.setFiltered(1);
            list.broadcastChatMessage(line.filter(mask), player, type);
            list.broadcastChatMessage(PlayerChatMessage.unsigned(id, "/command"), player, type);
            list.broadcastChatMessage(PlayerChatMessage.system("system"), player, type);
            list.broadcastChatMessage(line, other, type);
            require(memory.messages(id).isEmpty() && memory.messages(other.getUUID()).isEmpty(), "excluded chat");
            for (int i = 0; i < 50; i++)
                list.broadcastChatMessage(PlayerChatMessage.unsigned(id, "message " + i), player, type);
            list.broadcastChatMessage(line, player, type);
            list.broadcastChatMessage(line, player, type);
            list.broadcastChatMessage(PlayerChatMessage.unsigned(other.getUUID(), "second"), other,
                    ChatType.bind(ChatType.CHAT, other));
            var lines = memory.messages(id);
            require(lines.size() == 50 && lines.getFirst().equals("message 2")
                    && lines.subList(48, 50).equals(List.of("repeat", "repeat"))
                    && memory.messages(other.getUUID()).equals(List.of("second")), "per-speaker ordered history");
            config.set("privacy.historyLimit", 1).apply();
            list.broadcastChatMessage(PlayerChatMessage.unsigned(id, "latest"), player, type);
            config.set("privacy.historyLimit", 50).apply();
            require(memory.messages(id).equals(List.of("latest")), "smaller limit trims permanently on write");

            level.setBlock(pos, Blocks.BED.red().defaultBlockState(), Block.UPDATE_NONE);
            var bed = LevelData.RespawnData.of(level.dimension(), pos, 12, 3);
            player.setRespawnPosition(new ServerPlayer.RespawnConfig(bed, false), false);
            require(record.bed().orElseThrow().equals(bed.globalPos()), "bed recorded");
            var anchor = new ServerPlayer.RespawnConfig(LevelData.RespawnData.of(Level.NETHER, pos.above(), 0, 0), false);
            player.setRespawnPosition(anchor, false);
            require(record.respawn().orElseThrow().equals(anchor) && record.bed().orElseThrow().equals(bed.globalPos()),
                    "anchor updates spawn independently of bed");
            player.setRespawnPosition(null, false);
            require(record.respawn().isEmpty(), "personal spawn cleared");
            config.set("privacy.rememberLocations", false).set("privacy.rememberLogins", false).apply();
            PlayerMemory.join(other);
            PlayerMemory.leave(other);
            require(memory.get(other.getUUID()).logout().isEmpty() && memory.get(other.getUUID()).completedSessions() == 0,
                    "disabled observation");
            config.set("privacy.rememberLocations", true).set("privacy.rememberLogins", true).apply();
            player.snapTo(101.25, 80, -7.75, 43, -12);
            list.remove(player);
            var logout = record.logout().orElseThrow();
            require(record.completedSessions() == 1 && logout.dimension().equals(level.dimension())
                    && logout.position().equals(player.position()) && logout.yaw() == 43 && logout.pitch() == -12,
                    "real disconnect stores exact location and completes session");
            var when = LocalDateTime.of(2026, 12, 27, 23, 30);
            memory.login(other.getUUID(), when, 100);
            memory.finishSession(other.getUUID(), 30_000_000_100L);
            memory.login(other.getUUID(), when.plusWeeks(1), 0);
            memory.finishSession(other.getUUID(), 90_000_000_000L);
            var habits = memory.get(other.getUUID());
            require(habits.joinsAt(when) == 2 && habits.joinsAt(when.plusHours(1)) == 0
                    && habits.averageSeconds() == 60, "weekday, hour and session duration");
            PlayerMemory.clearMessages(server);
            require(memory.messages(id).isEmpty() && record.logout().isPresent() && habits.joinsAt(when) == 2,
                    "clearing chat preserves non-chat observations");
        } finally {
            if (list.getPlayers().contains(player)) list.remove(player);
            level.setBlock(pos, old, Block.UPDATE_NONE);
            store.set(PlayerMemory.TYPE, before);
        }
        System.out.println("NIGHTCHECK OK public chat only, UUID isolation, newest 50, bed, respawn, join habits and logout");
    }
}
