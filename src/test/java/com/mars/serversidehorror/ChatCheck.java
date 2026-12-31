package com.mars.serversidehorror;

import java.nio.file.Files;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.network.chat.contents.TranslatableContents;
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

    private static boolean joined(List<Packet<?>> packets, String name) {
        return packets.stream().anyMatch(packet -> packet instanceof ClientboundSystemChatPacket message
                && message.content().getContents() instanceof TranslatableContents text
                && text.getKey().equals("multiplayer.player.joined")
                && text.getArgs().length == 1 && name.equals(text.getArgs()[0]));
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
            config.only().set("privacy.resolveTextures", false).set("privacy.recordChat", false);
            String tab = "events.tab_join.tuning.";
            for (String option : List.of("greeting", "question", "sleep", "reaction"))
                config.set(tab + option + "Percent", 100);
            for (String end : List.of("min", "max"))
                config.set(tab + end + "MessageTicks", 60).set(tab + end + "QuestionTicks", 200)
                        .set(tab + end + "ReactionTicks", 40);
            config.set(tab + "silentPercent", 0).set(tab + "goodbyePercent", 0).apply();
            var path = FabricLoader.getInstance().getConfigDir().resolve(Text.FILE);
            require(Files.isRegularFile(path) && Text.parse(Files.readString(path)).equals(language) && Text.ru(),
                    "first run writes bilingual chat file, Russian selected");
            var broken = Files.createTempFile(path.getParent(), "invalid-visitor", ".json");
            try {
                String invalid = "{\"ru\":{\"reactions\":[\"hello\"typo]}}";
                Files.writeString(broken, invalid);
                Text.load(broken);
                require(Files.readString(broken).equals(invalid) && Text.language().lines().greetings().equals(Text.Pool.EMPTY)
                        && Text.language().lines().reactions().equals(Text.Pool.EMPTY), "invalid file preserved and chat muted");
            } finally {
                Text.install(language);
                Files.deleteIfExists(broken);
            }
            for (var guest : ConfigLists.VISITORS) for (var line : guest.messages())
                require(!line.equals(Text.tr(line)), "Russian visitor " + line);
            for (var id : EventId.ALL)
                require(!Text.tr(id.trigger.name()).equals(id.trigger.name()) && !Text.tr(id.scope.name()).equals(id.scope.name()),
                        "localized trigger and scope " + id);
            for (String bad : List.of("{\"language\":\"other\"}", "{\"ru\":{\"greetings\":[4]}}",
                    "{\"ru\":{\"sleep\":{\"groups\":[]}}}", "{\"en\":{\"questions\":{\"single\":[false]}}}",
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
                    {"ru":{"greetings":{"single":["дарова"],"group":["дарова"]},"questions":{"single":["где вы?"],"group":["где вы?"]},"sleep":{"single":["спать пора"],"group":["спать пора"]},"reactions":{"single":["ого!"],"group":["ого!"]}}}
                    """));
            manager.setTotalTicks(clock, 6000);
            packets.clear();
            require(commands.execute("horror join Birch 40", source) == 1, "start conversation");
            ticks(59);
            require(speech(packets).isEmpty() && joined(packets, "Birch"), "localized join before Russian greeting");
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
                    {"language":"en","en":{"greetings":{"single":["hello there"],"group":["hello there"]},"sleep":{"single":[],"group":[]},"reactions":{"single":["hmm"],"group":["hmm"]}}}
                    """));
            packets.clear();
            commands.execute("horror help", source);
            commands.execute("horror join Pine 30", source);
            ticks(240);
            require(feedback(packets, "Watchers") && joined(packets, "Pine") &&
                    speech(packets).equals(List.of("hello there")), "English, custom lines and empty category");
            players.broadcastChatMessage(PlayerChatMessage.unsigned(viewer.getUUID(), "hello"), viewer,
                    ChatType.bind(ChatType.CHAT, viewer));
            ticks(40);
            require(speech(packets).equals(List.of("hello there", "hmm")), "viewer also triggers reaction");
            commands.execute("horror stop", source);
            manager.setTotalTicks(clock, 6000);
            config.set("events.visitor.tuning.chat", false).apply();
            checkAudience(source, other, packets, () -> manager.setTotalTicks(clock, 14000));
            commands.execute("horror stop", source);
            manager.setTotalTicks(clock, 6000);
            checkLearning(source, other, packets, config, () -> manager.setTotalTicks(clock, 14000));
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

    private static void checkLearning(CommandSourceStack source, ServerPlayer other, List<Packet<?>> packets,
                                      TestSettings config, Runnable sunset) throws Exception {
        var server = source.getServer();
        var players = server.getPlayerList();
        var storage = server.overworld().getDataStorage();
        var original = PlayerMemory.of(server);
        var memory = new PlayerMemory();
        var viewer = source.getPlayerOrException();
        var commands = server.getCommands().getDispatcher();
        var type = ChatType.bind(ChatType.CHAT, other);
        try {
            storage.set(PlayerMemory.TYPE, memory);
            config.set("privacy.recordChat", true).set("events.tab_join.tuning.learnedOneIn", 1).apply();
            Text.install(Text.parse("""
                    {"ru":{"greetings":{"single":["общий привет"],"group":["общий привет"]},"questions":{"single":["общий вопрос"],"group":["общий вопрос"]},"reactions":{"single":["ответ"],"group":["ответ"]}}}
                    """));
            for (String text : List.of("Всем привет!", "ты где?", "вы где", "ложитесь пж", "hello", "hey everyone"))
                players.broadcastChatMessage(PlayerChatMessage.unsigned(other.getUUID(), text), other, type);
            packets.clear();
            require(commands.execute("horror join Maple 30", source) == 1, "unrelated mimic learns public chat");
            ticks(60);
            require(speech(packets).equals(List.of("Всем привет!")), "learned group greeting in server language");
            players.broadcastChatMessage(PlayerChatMessage.unsigned(other.getUUID(), "кайф"), other, type);
            ticks(140);
            require(speech(packets).equals(List.of("Всем привет!", "ответ", "вы где")),
                    "reaction avoids echo, group question without question mark");
            players.broadcastChatMessage(PlayerChatMessage.unsigned(other.getUUID(), "новость"), other, type);
            ticks(40);
            sunset.run();
            ticks(40);
            require(speech(packets).equals(List.of("Всем привет!", "ответ", "вы где", "кайф", "ложитесь пж"))
                    && memory.messages(other.getUUID()).size() == 8 && memory.messages(viewer.getUUID()).isEmpty(),
                    "later learned reaction and sleep request, no feedback loop");
            commands.execute("horror stop", source);
            packets.clear();
            config.set("events.tab_join.tuning.learnedOneIn", 0).apply();
            commands.execute("horror join Cedar 30", source);
            ticks(60);
            require(speech(packets).equals(List.of("общий привет")), "configured-only dialogue");
            System.out.println("NIGHTCHECK OK new public messages shared across mimic names in all four categories");
        } finally {
            PlayerEvents.stop(viewer);
            storage.set(PlayerMemory.TYPE, original);
        }
    }

    private static void checkAudience(CommandSourceStack source, ServerPlayer other, List<Packet<?>> packets,
                                      Runnable sunset) throws Exception {
        var viewer = source.getPlayerOrException();
        var players = source.getServer().getPlayerList();
        var commands = source.getServer().getCommands().getDispatcher();
        try {
            Text.parse("""
                    {"ru":{"sleep":["test"]}}
                    """);
            throw new AssertionError("Unexpected ungrouped dialogue");
        } catch (IllegalArgumentException expected) {}
        var english = Text.parse("{\"language\":\"en\"}").lines();
        require(english.greetings().group().contains("hi everyone") && !english.greetings().single().contains("hi everyone"),
                "English defaults distinguish groups");
        Text.install(Text.parse("""
                {"ru":{
                  "greetings":{"single":["привет"],"group":["всем привет"]},
                  "questions":{"single":["ты где?"],"group":["вы где?"]},
                  "reactions":{"single":[],"group":["вы серьёзно?"]},
                  "sleep":{"single":["ложись"],"group":["ложитесь"]}
                }}
                """));
        require(ScriptedVisitor.messages(ConfigLists.VISITORS.getFirst()).group().contains("хочу с вами поиграть"),
                "scripted visitor addresses a group");
        int index = players.getPlayers().indexOf(other);
        require(index >= 0 && players.getPlayers().size() == 2, "two connected viewers");
        require(commands.execute("horror join Hidden 60", source.withEntity(other)) == 1, "other viewer's private guest");
        players.getPlayers().remove(index);
        try {
            packets.clear();
            require(commands.execute("horror join Pine 30", source) == 1
                    && commands.execute("horror visitor", source) == 1, "silent scripted guest");
            ticks(60);
            require(speech(packets).equals(List.of("всем привет")), "visible silent guest counts for greeting");
            commands.execute("horror stop", source);
            packets.clear();
            require(commands.execute("horror join Birch 40", source) == 1
                    && commands.execute("horror join Short 3", source) == 1, "visitors with different lifetimes");
            ticks(60);
            require(speech(packets).equals(List.of("привет")) && Visitors.KEY.of(other).entries().size() == 1,
                    "exclude speaker, other viewer's guest and guest expiring on this tick");
            players.broadcastChatMessage(PlayerChatMessage.unsigned(viewer.getUUID(), "ку"), viewer,
                    ChatType.bind(ChatType.CHAT, viewer));
            ticks(30);
            require(commands.execute("horror join Elm 30", source) == 1, "visible guest joins during reaction delay");
            ticks(10);
            require(speech(packets).equals(List.of("привет", "вы серьёзно?")), "late guest counts at delivery");
            require(commands.execute("horror leave Elm", source) == 1, "visible guest leaves");
            ticks(100);
            require(speech(packets).equals(List.of("привет", "вы серьёзно?", "ты где?")), "back to one listener");
        } finally {
            players.getPlayers().add(index, other);
            PlayerEvents.stop(other);
        }
        sunset.run();
        ticks(40);
        require(speech(packets).equals(List.of("привет", "вы серьёзно?", "ты где?", "ложитесь")),
                "the returning real player counts for sleep");
        System.out.println("NIGHTCHECK OK per-viewer chat audience, simultaneous departure and delayed reactions");
    }
}
