package com.mars.serversidehorror;

import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import static com.mars.serversidehorror.SettingsCheck.require;

/** Real Brigadier paths, two viewers and private packet assertions on the smoke server. */
public final class ChainCheck {
    private static void ticks(int count) {
        for (int i = 0; i < count; i++) PlayerEvents.tick();
    }

    private static long count(List<Packet<?>> packets, Class<?> type) {
        return packets.stream().filter(type::isInstance).count();
    }

    private static long system(List<Packet<?>> packets, String text) {
        return packets.stream().filter(ClientboundSystemChatPacket.class::isInstance)
                .map(ClientboundSystemChatPacket.class::cast).filter(p -> p.content().getString().contains(text)).count();
    }

    private static List<TranslatableContents> notices(List<Packet<?>> packets, String key) {
        return packets.stream().filter(ClientboundSystemChatPacket.class::isInstance)
                .map(ClientboundSystemChatPacket.class::cast).filter(p -> !p.overlay())
                .map(p -> p.content().getContents()).filter(TranslatableContents.class::isInstance)
                .map(TranslatableContents.class::cast).filter(t -> t.getKey().equals(key)).toList();
    }

    private static void locale(ServerPlayer viewer, String language) {
        var info = viewer.clientInformation();
        viewer.updateOptions(new ClientInformation(language, info.viewDistance(), info.chatVisibility(),
                info.chatColors(), info.modelCustomisation(), info.mainHand(), info.textFilteringEnabled(),
                info.allowsListing(), info.particleStatus()));
    }

    private static List<String> chat(List<Packet<?>> packets) {
        return packets.stream().filter(ClientboundDisguisedChatPacket.class::isInstance)
                .map(ClientboundDisguisedChatPacket.class::cast).map(p -> p.message().getString()).toList();
    }

    public static void run(CommandSourceStack first, ServerPlayer viewer, BlockPos at, List<Packet<?>> packets) throws Exception {
        var cmd = first.getServer().getCommands().getDispatcher();
        var source = first.withEntity(viewer);
        var player = first.getPlayerOrException();
        var lang = Text.language();
        var client = viewer.clientInformation();
        var previous = viewer.position();
        float yaw = viewer.getYRot(), pitch = viewer.getXRot();
        try (var cfg = new TestSettings()) {
            viewer.snapTo(at, 0, 0);
            locale(viewer, "ru_ru");
            String tab = "events.tab_join.tuning.";
            cfg.only().set("privacy.resolveTextures", false).set("privacy.recordChat", false)
                    .set(tab + "silentPercent", 100).set(tab + "greetingPercent", 0)
                    .set(tab + "questionPercent", 0).set(tab + "sleepPercent", 0)
                    .set(tab + "reactionPercent", 0).set(tab + "goodbyePercent", 100)
                    .set(tab + "minMessageTicks", 40).set(tab + "maxMessageTicks", 40)
                    .set(tab + "minGoodbyeTicks", 40).set(tab + "maxGoodbyeTicks", 40)
                    .set("events.void_loop.tuning.greetingPercent", 0).apply();
            Text.install(Text.parse("""
                    {"ru":{"goodbyes":{"single":["пока"],"group":["всем пока"]}}}
                    """));
            packets.clear();
            require(cmd.execute("horror join Pine 15", source) == 1
                    && cmd.execute("horror join Birch 15 silent", source) == 1, "silent visitors");
            ticks(70);
            EventCatalog.publicMessage(player, "ку");
            ticks(230);
            require(chat(packets).isEmpty() && notices(packets, "multiplayer.player.joined").size() == 2
                    && notices(packets, "multiplayer.player.left").size() == 2, "localized silent visits");
            cfg.set(tab + "silentPercent", 0).set(tab + "greetingPercent", 100).apply();
            packets.clear();
            cmd.execute("horror join Cedar 15 silent", source);
            ticks(300);
            require(chat(packets).isEmpty(), "silent command overrides speech");
            cfg.set(tab + "silentPercent", 100).set(tab + "greetingPercent", 0).apply();
            packets.clear();
            cmd.execute("horror join Cedar 15 normal", source);
            ticks(50);
            EventCatalog.publicMessage(player, "ку");
            ticks(209);
            require(chat(packets).isEmpty(), "skipped greeting and reaction");
            ticks(41);
            require(chat(packets).equals(List.of("всем пока")), "normal mode bypasses full silence only");

            packets.clear();
            require(cmd.execute("horror chain void Ash", first) == 1, "start another viewer's chain");
            ticks(1700);
            require(packets.isEmpty(), "entire chain is private");
            require(cmd.execute("horror chain void " + player.getScoreboardName(), source) == 0, "reject real name");
            packets.clear();
            var part = Visitors.KEY.of(viewer);
            require(cmd.execute("horror chain void Ash", source) == 1, "start void loop");
            require(cmd.execute("horror chain dimension Pine", source) == 0, "no overlapping sequences");
            ticks(799);
            require(notices(packets, "death.attack.outOfWorld").isEmpty(), "no early void death");
            ticks(900);
            int ordinary = notices(packets, "death.attack.outOfWorld").size();
            String last = "Ash didn't want to live in the same world as Ash";
            var lines = packets.stream().filter(ClientboundSystemChatPacket.class::isInstance)
                    .map(ClientboundSystemChatPacket.class::cast).map(p -> p.content().getString()).toList();
            require(ordinary >= 9 && ordinary <= 14 && notices(packets, "death.attack.outOfWorld.player").size() == 1
                    && lines.lastIndexOf("Ash fell out of the world") + 1 == lines.indexOf(last)
                    && system(packets, "Ash left the game") == 1
                    && !part.playing() && part.entries().isEmpty() && chat(packets).isEmpty()
                    && count(packets, ClientboundPlayerInfoRemovePacket.class) == 1, "bounded deaths and one departure");
            packets.clear();
            cmd.execute("horror chain dimension Ash", source);
            ticks(320);
            require(notices(packets, "chat.type.advancement.task").size() == 2
                    && system(packets, "Ash выпал из мира, сражаясь с Ash") == 1
                    && count(packets, ClientboundAddEntityPacket.class) == 0 && !part.playing(), "cosmetic dimension trip");
            packets.clear();
            cmd.execute("horror chain last_message Ash", source);
            ticks(244);
            int beforeDeath = packets.size();
            ticks(1);
            require(packets.size() == beforeDeath + 1 && packets.getLast() instanceof ClientboundSystemChatPacket death
                    && !death.overlay() && death.content().getString().matches("Ash .+ Ash"), "private fake death at tick 245");
            ticks(654);
            require(chat(packets).equals(List.of("ку")) && part.entries().isEmpty() && part.playing()
                    && !part.canVisit("ash"), "invisible reserved name");
            ticks(1);
            require(chat(packets).equals(List.of("ку", "ку")) && !part.playing() && part.canVisit("ash"),
                    "one echo exactly thirty seconds after departure");
            packets.clear();
            cmd.execute("horror chain other_you Ash", source);
            var fake = part.entries().iterator().next();
            ticks(371);
            require(chat(packets).equals(List.of("вы где?", "я вас вижу"))
                    && packets.stream().anyMatch(p -> p instanceof ClientboundAddEntityPacket spawn
                    && spawn.getUUID().equals(fake.getUUID())), "matching private apparition from cover");
            ticks(220);
            require(count(packets, ClientboundRemoveEntitiesPacket.class) == 1
                    && !part.playing() && part.entries().isEmpty(), "glimpse removed and TAB cleared");
            cmd.execute("horror chain last_message Ash", source);
            ticks(320);
            EventCatalog.realJoin("aSH");
            packets.clear();
            ticks(920);
            require(!part.playing() && packets.isEmpty(), "real join cancels hidden guest");
            cmd.execute("horror join Pine 120 silent", source);
            cmd.execute("horror chain void Ash", source);
            require(cmd.execute("horror chain stop", source) == 1 && !part.playing()
                    && part.entries().size() == 1 && part.visitor("Pine").isPresent(), "scoped cancellation");
            cmd.execute("horror leave Pine", source);
            cmd.execute("horror chain dimension Ash", source);
            cfg.set("events.wrong_dimension.enabled", false).apply();
            ticks(1);
            require(!part.playing() && part.entries().isEmpty(), "policy cancellation");
            cfg.set("events.void_loop.tuning.speed", 4).set("events.void_loop.tuning.greetingPercent", 100).apply();
            packets.clear();
            cmd.execute("horror chain void Oak", source);
            int elapsed = 0;
            while (elapsed++ < 420 && notices(packets, "death.attack.outOfWorld").size() < 6) ticks(1);
            require(notices(packets, "death.attack.outOfWorld").size() == 6 && chat(packets).equals(List.of("ку")), "enter final burst");
            cmd.execute("horror chain stop", source);
            packets.clear();
            ticks(420);
            require(!part.playing() && packets.isEmpty(), "stop cancels remaining burst");
            var storage = first.getServer().overworld().getDataStorage();
            var original = ProfileStore.of(first.getServer());
            try {
                storage.set(ProfileStore.TYPE, new ProfileStore(List.of(new com.mojang.authlib.GameProfile(
                        java.util.UUID.randomUUID(), "NaturalTest"))));
                cfg.only("wrong_dimension").set("events.wrong_dimension.enabled", true)
                        .set("privacy.readPlayerFiles", false).set("events.wrong_dimension.oneIn", 1).apply();
                packets.clear();
                NaturalEvents.tick(viewer);
                require(part.playing() && part.visitor("NaturalTest").isPresent(), "natural dimension story uses offline profile");
                ticks(320);
                require(!part.playing() && system(packets, "NaturalTest left the game") == 1
                        && system(packets, "NaturalTest выпал из мира, сражаясь с NaturalTest") == 1,
                        "natural sequence ends without another chain");
            } finally {
                storage.set(ProfileStore.TYPE, original);
            }
            packets.clear();
            require(cmd.execute("horror chain dimension .Birch", source) == 1, "named Bedrock visitor");
            ticks(259);
            locale(viewer, "en_GB");
            ticks(61);
            require(system(packets, ".Birch fell out of the world while fighting .Birch") == 1
                    && count(packets, ClientboundPlayerCombatKillPacket.class) == 0, "live English locale on a Russian server");
            Text.install(Text.parse("{\"language\":\"en\"}"));
            locale(viewer, "RU-RU");
            packets.clear();
            require(cmd.execute("horror target " + viewer.getScoreboardName() + " chain dimension Ash", first) == 1,
                    "operator starts a sequence for a Russian viewer");
            ticks(320);
            require(system(packets, "Ash выпал из мира, сражаясь с Ash") == 1, "target locale overrides issuer and server");
            locale(viewer, "fr_fr");
            packets.clear();
            require(cmd.execute("horror chain dimension Ash", source) == 1, "French visitor sequence");
            ticks(320);
            var localized = notices(packets, "death.attack.outOfWorld.player");
            require(localized.size() == 1 && java.util.Arrays.equals(localized.getFirst().getArgs(), new Object[]{"Ash", "Ash"}),
                    "other languages get vanilla void combat with both names");
            cmd.execute("horror chain dimension Ash", source);
            ticks(259);
            EventCatalog.realJoin("aSH");
            packets.clear();
            ticks(61);
            require(!part.playing() && packets.isEmpty(), "real login preempts the fake death");
            var session = PlayerEvents.of(viewer);
            var saved = session.random;
            try {
                session.random = new net.minecraft.world.level.levelgen.LegacyRandomSource(245) {
                    int cause;
                    @Override public int nextInt(int bound) { return bound == 5 ? cause++ : super.nextInt(bound); }
                };
                for (String cause : List.of("was killed by", "was slain by", "was shot by",
                        "drowned while trying to escape", "hit the ground too hard while trying to escape")) {
                    packets.clear();
                    require(cmd.execute("horror chain last_message Ash", source) == 1, "localized last message");
                    ticks(245);
                    require(system(packets, "Ash " + cause + " Ash") == 1
                            && packets.getLast() instanceof ClientboundSystemChatPacket message
                            && message.content().getContents() instanceof TranslatableContents, "localized " + cause);
                    cmd.execute("horror chain stop", source);
                }
            } finally {
                session.random = saved;
            }
            cfg.set("capabilities.visitorMessages", false).apply();
            require(cmd.execute("horror chain void Ash", source) == 0, "global silence blocks sequence");
            System.out.println("NIGHTCHECK OK four private visitor chains, viewer locale, fake double deaths, silent and normal visits, goodbye and scoped cancellation");
        } finally {
            viewer.updateOptions(client);
            PlayerEvents.stop(player);
            PlayerEvents.stop(viewer);
            viewer.snapTo(previous.x, previous.y, previous.z, yaw, pitch);
            Text.install(lang);
            packets.clear();
        }
    }
}
