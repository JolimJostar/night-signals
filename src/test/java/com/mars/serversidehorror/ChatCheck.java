package com.mars.serversidehorror;

import java.nio.file.Files;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundDisguisedChatPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.clock.WorldClocks;
import static com.mars.serversidehorror.SettingsCheck.require;

public final class ChatCheck {
    private static void ticks(int n) {
        for (int i = 0; i < n; i++) PlayerEvents.tick();
    }

    private static List<String> speech(List<Packet<?>> packets) {
        return packets.stream().filter(ClientboundDisguisedChatPacket.class::isInstance)
                .map(ClientboundDisguisedChatPacket.class::cast).map(p -> p.message().getString()).toList();
    }

    private static boolean feedback(List<Packet<?>> packets, String fragment) {
        return packets.stream().filter(ClientboundSystemChatPacket.class::isInstance)
                .map(ClientboundSystemChatPacket.class::cast).anyMatch(p -> p.content().getString().contains(fragment));
    }

    public static void run(CommandSourceStack source, ServerPlayer other, List<Packet<?>> packets) throws Exception {
        var viewer = source.getPlayerOrException();
        var server = source.getServer();
        var commands = server.getCommands().getDispatcher();
        var level = viewer.level();
        var clock = level.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK).getOrThrow(WorldClocks.OVERWORLD);
        var manager = level.clockManager();
        var original = manager.getInstance(clock).totalTicks();
        var language = Text.language();
        var memory = PlayerMemory.of(server);
        var before = memory.messages(other.getUUID());
        var publicType = ChatType.bind(ChatType.CHAT, other);
        var msg = PlayerChatMessage.unsigned(other.getUUID(), "проверка");
        var players = server.getPlayerList();
        try (var config = new TestSettings()) {
            config.only().set("privacy.resolveTextures", false).set("privacy.recordChat", false).apply();
            var path = FabricLoader.getInstance().getConfigDir().resolve(Text.FILE);
            require(Files.isRegularFile(path) && Text.parse(Files.readString(path)).equals(language) && Text.ru(),
                    "first run writes bilingual chat file, Russian selected");
            var broken = Files.createTempFile(path.getParent(), "invalid-visitor", ".json");
            try {
                String invalid = "{\"ru\":{\"reactions\":[\"hello\"typo]}}";
                Files.writeString(broken, invalid);
                Text.load(broken);
                require(Files.readString(broken).equals(invalid) && Text.language().lines().greetings().isEmpty()
                        && Text.language().lines().reactions().isEmpty(), "invalid file preserved and chat muted");
            } finally {
                Text.install(language);
                Files.deleteIfExists(broken);
            }
            for (String line : ConfigLists.SIGNS)
                require(line.isBlank() || !line.equals(Text.tr(line)), "Russian sign " + line);
            for (var guest : ConfigLists.VISITORS) for (var line : guest.messages())
                require(!line.equals(Text.tr(line)), "Russian visitor " + line);
            for (var id : EventId.ALL)
                require(!Text.tr(id.trigger.name()).equals(id.trigger.name()) && !Text.tr(id.scope.name()).equals(id.scope.name()),
                        "localized trigger and scope " + id);
            for (String bad : List.of("{\"language\":\"other\"}", "{\"ru\":{\"greetings\":[4]}}",
                    "{\"ru\":{\"sleep\":[\"a\\nb\"]}}", "{\"en\":{\"typo\":[]}}")) {
                try { Text.parse(bad); throw new AssertionError("accepted invalid chat file"); }
                catch (IllegalArgumentException expected) { /* bad type or key */ }
            }
            packets.clear();
            commands.execute("horror help", source);
            commands.execute("horror explain tab_join", source);
            commands.execute("horror leave Absent", source);
            require(feedback(packets, "Наблюдатель") && feedback(packets, "Автоматически")
                    && feedback(packets, "нет такого гостя"), "Russian help, diagnostics and command errors");
            Text.install(Text.parse("""
                    {"ru":{"greetings":["дарова"],"questions":["где вы?"],"sleep":["спать пора"],"reactions":["ого!"]}}
                    """));
            manager.setTotalTicks(clock, 6000);
            packets.clear();
            require(commands.execute("horror join Birch 40", source) == 1, "start conversation");
            ticks(59);
            require(speech(packets).isEmpty() && feedback(packets, "Birch присоединился"), "join before greeting");
            ticks(1);
            require(speech(packets).equals(List.of("дарова")), "one configured greeting");
            players.broadcastChatMessage(msg, other, ChatType.bind(ChatType.MSG_COMMAND_INCOMING, other));
            players.broadcastChatMessage(msg, other.createCommandSourceStack(), publicType);
            ticks(45);
            require(speech(packets).size() == 1, "private and command lines do not trigger reactions");
            players.broadcastChatMessage(msg, other, publicType);
            players.broadcastChatMessage(msg, other, publicType);
            ticks(39);
            require(speech(packets).size() == 1, "reaction delay");
            ticks(56);
            require(speech(packets).equals(List.of("дарова", "ого!", "где вы?"))
                    && memory.messages(other.getUUID()).equals(before), "one reaction without recording and daytime question");
            manager.setTotalTicks(clock, 14000);
            ticks(130);
            require(speech(packets).equals(List.of("дарова", "ого!", "где вы?", "спать пора")),
                    "one sleep request after sunset");
            players.broadcastChatMessage(msg, other, publicType);
            EventCatalog.realJoin("Birch");
            ticks(50);
            require(speech(packets).size() == 4 && Visitors.KEY.of(viewer).entries().isEmpty(),
                    "login removes pending reaction and visitor");
            packets.clear();
            commands.execute("horror join Larch 30", source);
            ticks(240);
            require(speech(packets).equals(List.of("дарова", "спать пора")), "night replaces question");
            commands.execute("horror stop", source);
            Text.install(Text.parse("""
                    {"language":"en","en":{"greetings":["hello there"],"sleep":[],"reactions":["hmm"]}}
                    """));
            packets.clear();
            commands.execute("horror help", source);
            commands.execute("horror join Pine 30", source);
            ticks(240);
            require(feedback(packets, "Watchers") && feedback(packets, "Pine joined") &&
                    speech(packets).equals(List.of("hello there")), "English, custom lines and empty category");
            players.broadcastChatMessage(PlayerChatMessage.unsigned(viewer.getUUID(), "hello"), viewer,
                    ChatType.bind(ChatType.CHAT, viewer));
            ticks(40);
            require(speech(packets).equals(List.of("hello there", "hmm")), "viewer also triggers reaction");
            commands.execute("horror stop", source);
            config.set("events.tab_join.tuning.chat", false).apply();
            packets.clear();
            commands.execute("horror join Cedar 30", source);
            players.broadcastChatMessage(msg, other, publicType);
            ticks(250);
            require(speech(packets).isEmpty(), "chat switch mutes all categories");
        } finally {
            PlayerEvents.stop(viewer);
            Text.install(language);
            manager.setTotalTicks(clock, original);
            packets.clear();
        }
        System.out.println("NIGHTCHECK OK Russian and English, custom greetings, questions, sleep, public reactions and cleanup");
    }
}
