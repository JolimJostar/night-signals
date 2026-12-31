package com.mars.serversidehorror;

import com.mojang.authlib.GameProfile;
import java.nio.file.Files;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundDisguisedChatPacket;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import org.geysermc.geyser.api.GeyserApi.Session;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;

import static com.mars.serversidehorror.EventCause.*;
import static com.mars.serversidehorror.EventId.*;
import static com.mars.serversidehorror.EventOutcome.Phase.*;
import static com.mars.serversidehorror.SettingsCheck.require;

public final class ModuleCheck {
    private static final class Operator extends ServerPlayer {
        final List<Component> received = new ArrayList<>();

        Operator(ServerLevel level, String name) {
            super(level.getServer(), level, new GameProfile(UUID.randomUUID(), name), ClientInformation.createDefault());
        }

        @Override public void sendSystemMessage(Component message) { received.add(message); }
    }

    private static void feedback(ServerLevel level) throws Exception {
        var issuer = new Operator(level, "SenderProbe");
        var recipient = new Operator(level, "AdminProbe");
        var other = new Operator(level, "OtherOp");
        var group = List.of(issuer, recipient, other);
        var players = level.getServer().getPlayerList().getPlayers();
        var file = Files.createTempFile("night-feedback", ".txt");
        try {
            for (var player : group) TestSettings.operator(player, true);
            players.addAll(group);
            var source = issuer.createCommandSourceStack();
            var line = Component.literal("Command feedback probe");
            source.sendSuccess(() -> line, true);
            require(group.stream().allMatch(p -> p.received.size() == 1), "vanilla admin copies without local filter");
            group.forEach(p -> p.received.clear());
            Files.writeString(file, "AdminProbe\n");
            CommonClass.loadFeedbackRecipient(file);
            source.sendSuccess(() -> line, true);
            require(issuer.received.equals(List.of(line)) && recipient.received.size() == 1
                    && other.received.isEmpty(), "only sender and exact admin receive feedback");
            recipient.createCommandSourceStack().sendSuccess(() -> line, true);
            require(recipient.received.size() == 2 && issuer.received.size() == 1 && other.received.isEmpty(),
                    "no duplicate when recipient issues command");
            Files.writeString(file, "adminprobe");
            CommonClass.loadFeedbackRecipient(file);
            source.sendSuccess(() -> line, true);
            require(recipient.received.size() == 2 && issuer.received.size() == 2 && other.received.isEmpty(),
                    "no case folding or fallback broadcast");
            players.remove(recipient);
            TestSettings.operator(recipient, false);
            players.add(recipient);
            Files.writeString(file, "AdminProbe");
            CommonClass.loadFeedbackRecipient(file);
            source.sendSuccess(() -> line, true);
            require(recipient.received.size() == 2 && issuer.received.size() == 3 && other.received.isEmpty(),
                    "filter grants no operator rights");
            System.out.println("NIGHTCHECK OK admin copies restricted, direct replies intact, exact name and op required");
        } finally {
            players.removeAll(group);
            for (var player : group) TestSettings.operator(player, false);
            Files.deleteIfExists(file);
            CommonClass.loadFeedbackRecipient(file);
        }
    }

    public static void access(CommandSourceStack op, ServerPlayer guest, List<Packet<?>> packets,
                              List<ClientboundSoundPacket> sounds) throws Exception {
        var server = op.getServer();
        feedback(op.getLevel());
        var commands = server.getCommands().getDispatcher();
        var issuer = op.getPlayerOrException();
        var name = guest.getGameProfile().name();
        var prefix = "horror target " + name + " ";
        var nonOp = op.withEntity(guest);
        try (var config = new TestSettings()) {
            PlayerEvents.stopAll();
            config.only("sprint", "long_night", "door_unload", "stuck_door")
                    .set("events.sprint.oneIn", 1).set("eventWhitelist", List.of(name)).apply();
            require(!commands.getRoot().getChild("horror").canUse(nonOp), "non-op blocked");
            for (var root : List.of("resetMessages", "listFakeJoiner", "removeFakeJoiner", "addFakeJoiner",
                    "spawnFakePlayer", "fakeSteps", "fakeMining", "fakeSprint", "setLongNight", "hitPlayerLightning",
                    "particleJumpScare", "playScarySound", "startRandomFire", "breakTorches", "replaceTorches", "removeLeaves"))
                require(commands.getRoot().getChild(root) == null, "unexpected command root " + root);
            for (var denied : List.of("horror help", prefix + "steps")) {
                try {
                    commands.execute(denied, nonOp);
                    throw new AssertionError("non-op ran " + denied);
                } catch (com.mojang.brigadier.exceptions.CommandSyntaxException expected) {}
            }
            NaturalEvents.tick(issuer);
            NaturalEvents.tick(guest);
            require(!EventRuntime.of(issuer).has(SPRINT) && EventRuntime.of(guest).has(SPRINT)
                    && StuckDoor.KEY.find(issuer) == null && !EventPolicy.eligible(issuer),
                    "only listed viewer rolls, even when the other is an op");
            require(EventPolicy.natural(LONG_NIGHT, guest.level()) && !EventPolicy.natural(DOOR_UNLOAD, guest.level()),
                    "eligible clock, unattributable unload blocked");
            config.set("eventWhitelist", List.of("." + name, name.toLowerCase(java.util.Locale.ROOT))).apply();
            NaturalEvents.tick(guest);
            require(EventRuntime.of(guest).graceQueue.empty() && !EventPolicy.natural(LONG_NIGHT, guest.level())
                    && !EventRuntime.of(guest).request(WATCHER, GAZE).accepted()
                    && !EventRuntime.of(guest).request(EventCatalog.NIGHT_REACTION, NATURAL).accepted(),
                    "names are exact, no grace collection, gaze or midnight for excluded players");
            PlayerEvents.stopAll();
            sounds.clear();
            packets.clear();
            require(commands.execute(prefix + "steps", op) == 1 && Footsteps.busy(guest) && !Footsteps.busy(issuer),
                    "op targets unlisted guest");
            PlayerEvents.tick();
            require(sounds.isEmpty() && packets.stream().anyMatch(ClientboundSoundPacket.class::isInstance)
                    && packets.stream().noneMatch(net.minecraft.network.protocol.game.ClientboundSystemChatPacket.class::isInstance),
                    "target alone hears event, no command feedback");
            require(commands.execute(prefix + "stop", server.createCommandSourceStack()) == 1 && !Footsteps.busy(guest),
                    "console stops target");
            packets.clear();
            require(commands.execute(prefix + "jumpscare distant 4", op) == 1
                    && EventRuntime.of(guest).has(JUMPSCARE) && !EventRuntime.of(issuer).has(JUMPSCARE)
                    && packets.size() == 1 && packets.getFirst() instanceof ClientboundBundlePacket,
                    "only the selected viewer receives the distant mask");
            config.set("events.jumpscare.enabled", false).apply();
            PlayerEvents.tick();
            require(!EventRuntime.of(guest).has(JUMPSCARE) && packets.size() == 2
                    && packets.getLast() instanceof ClientboundRemoveEntitiesPacket removed
                    && removed.entityIds().size() > 1 && commands.execute(prefix + "jumpscare distant", op) == 0,
                    "disable immediately removes a target flash and rejects another");
            config.set("events.jumpscare.enabled", true).apply();
            packets.clear();
            try {
                Session.bedrock = guest.getUUID();
                require(commands.execute(prefix + "jumpscare 17", op) == 1
                        && EventRuntime.of(guest).has(JUMPSCARE) && !EventRuntime.of(issuer).has(JUMPSCARE)
                        && packets.size() == 1 && packets.getFirst() instanceof ClientboundBundlePacket burst
                        && burst.subPackets().iterator().next() instanceof ClientboundLevelParticlesPacket,
                        "Bedrock rendering follows the target instead of the command source");
                require(commands.execute(prefix + "stop", op) == 1 && packets.size() == 1
                        && !EventRuntime.of(guest).has(JUMPSCARE), "stop without a second burst");
            } finally {
                Session.bedrock = null;
            }
            packets.clear();
            require(commands.execute(prefix + "watcher peek", op) == 1 && EventRuntime.of(guest).queued(WATCHER)
                    && !EventRuntime.of(issuer).queued(WATCHER) && packets.isEmpty(),
                    "watcher retries on the target without leaking feedback");
            require(commands.execute(prefix + "watcher cancel", op) == 1 && !EventRuntime.of(guest).queued(WATCHER),
                    "issuer can cancel a targeted watcher");
            require(commands.execute(prefix + "join GuestProbe 30 silent", op) == 1
                    && TestEvents.visitors(guest).size() == 1 && TestEvents.visitors(issuer).isEmpty(),
                    "parameterized target dispatch");
            config.set("events.steps.manual", false).apply();
            require(commands.execute(prefix + "steps", op) == 0, "target respects manual veto");
            PlayerEvents.stopAll();
            config.only("sprint", "door_unload", "watcher").set("eventWhitelist", List.of(name)).apply();
            var pending = EventRuntime.of(guest).request(WATCHER, NATURAL);
            require(pending.queued(), "listed player can queue a natural watcher");
            config.set("eventWhitelist", List.of(issuer.getGameProfile().name())).apply();
            PlayerEvents.tick();
            require(!pending.live(), "delayed natural request rechecks the whitelist");
            PlayerEvents.stopAll();
            config.set("eventWhitelist", List.of()).apply();
            NaturalEvents.tick(issuer);
            NaturalEvents.tick(guest);
            require(EventRuntime.of(issuer).has(SPRINT) && EventRuntime.of(guest).has(SPRINT)
                    && EventPolicy.natural(DOOR_UNLOAD, guest.level()), "empty whitelist restores all");
            System.out.println("NIGHTCHECK OK event whitelist, OP access and targeted commands");
        } finally {
            PlayerEvents.stopAll();
            packets.clear();
            sounds.clear();
        }
    }

    private static List<String> variants(EventId id) {
        return switch (id) {
            case WATCHER -> List.of("horror watcher pass", "horror watcher door");
            case STARE -> List.of("horror stare watcher");
            case STARER -> List.of("horror starer Alex peek");
            case COPY -> List.of("horror copy step");
            case TAB_JOIN -> List.of("horror join Guest", "horror join Guest 2", "horror join Guest 2 silent",
                    "horror join Guest 2 normal");
            case VOID_LOOP, WRONG_DIMENSION, OTHER_YOU, LAST_MESSAGE -> List.of("horror " + id.command + " Guest");
            case JUMPSCARE -> List.of("horror jumpscare 1", "horror jumpscare distant 17",
                    "horror jumpscare distant", "horror jumpscare pool all");
            case KNOCKING -> List.of("horror knock door", "horror knock window");
            case SPLASH -> List.of("horror sound splash");
            case BACKROOMS -> List.of("horror backrooms next", "horror backrooms room", "horror backrooms 3",
                    "horror backrooms level 1", "horror backrooms boiler", "horror backrooms level boiler");
            default -> List.of();
        };
    }

    public static void run(CommandSourceStack op, BlockPos at, List<ClientboundSoundPacket> sounds,
                           List<ClientboundAddEntityPacket> displays) throws Exception {
        var player = op.getPlayerOrException();
        var rng = PlayerEvents.of(player).random;
        try {
            PlayerEvents.of(player).random = RandomSource.create(4921);
            SettingsCheck.run(player.level(), at);
            PerformanceCheck.run(player);
            vetoes(op);
            tuned(op, sounds);
            try (var config = new TestSettings()) {
                PlayerEvents.stop(player);
                config.only("sprint").isolate(SPRINT).set("events.sprint.oneIn", 1).apply();
                sounds.clear();
                NaturalEvents.tick(player);
                var runtime = EventRuntime.of(player);
                require(runtime.has(SPRINT) && !runtime.has(STEPS), "natural sprint with walk disabled");
                for (int i = 0; i < 19; i++) PlayerEvents.tick();
                require(!runtime.has(SPRINT) && sounds.size() == 6, "natural sprint finishes independently");
                PlayerEvents.stop(player);
                sounds.clear();
            }
            TuningCheck.run(op, at, sounds, displays);
            RuntimeCheck.run(player, at);
            EditCheck.run(op, at);
        } finally {
            PlayerEvents.stop(player);
            Jumpscares.disconnected(player);
            player.snapTo(at, 0, 0);
            sounds.clear();
            if (PlayerEvents.find(player) != null) PlayerEvents.find(player).random = rng;
        }
    }

    /** Check the two independent visitor timers at the packet boundary. Only synthetic history is used. */
    public static void visitorMessages(ServerPlayer viewer, List<Packet<?>> packets) throws Exception {
        var server = viewer.level().getServer();
        var storage = server.overworld().getDataStorage();
        var profiles = ProfileStore.of(server);
        var originalMemory = PlayerMemory.of(server);
        var language = Text.language();
        var memory = new PlayerMemory();
        var speaker = java.util.UUID.randomUUID();
        try (var config = new TestSettings()) {
            Text.install(Text.parse("{\"ru\":{\"greetings\":{\"single\":[\"здесь\"],\"group\":[\"здесь\"]}}}"));
            storage.set(PlayerMemory.TYPE, memory);
            storage.set(ProfileStore.TYPE, new ProfileStore(List.of(new com.mojang.authlib.GameProfile(
                    speaker, "ReplayProbe"))));
            config.set("privacy.resolveTextures", false).set("privacy.readPlayerFiles", false).set("privacy.historyLimit", 1)
                    .set("events.tab_join.tuning.learnedOneIn", 1)
                    .set("events.tab_join.tuning.silentPercent", 0).set("events.tab_join.tuning.greetingPercent", 100)
                    .set("events.tab_join.tuning.minMessageTicks", 3).set("events.tab_join.tuning.maxMessageTicks", 3)
                    .set("events.visitor.tuning.entries", List.of(new Tuning.Guest("TestGuest", List.of("scripted"))))
                    .set("events.visitor.tuning.minMessageTicks", 2).set("events.visitor.tuning.maxMessageTicks", 2);
            var players = server.getPlayerList().getPlayers();
            var other = players.stream().filter(p -> p != viewer).findFirst().orElseThrow();
            int index = players.indexOf(other);
            for (String mode : List.of("unknown", "recorded", "solo", "group", "reset", "optOut", "muted", "scripted", "short")) {
                PlayerEvents.stop(viewer);
                packets.clear();
                boolean script = mode.equals("scripted") || mode.equals("short");
                var id = script ? VISITOR : TAB_JOIN;
                PlayerMemory.clearMessages(server);
                if (!mode.equals("unknown")) {
                    memory.append(speaker, "outside retained window");
                    memory.append(other.getUUID(), mode.equals("solo") || mode.equals("group") ? "Всем привет!" : "Приветик!");
                }
                config.only(id.key).isolate(id).set("privacy.recordChat", true)
                        .set("capabilities.visitorMessages", true)
                        .set("events.visitor.tuning.minLifetimeTicks", mode.equals("short") ? 2 : 1000)
                        .set("events.visitor.tuning.maxLifetimeTicks", mode.equals("short") ? 2 : 1000).apply();
                var run = EventRuntime.of(viewer).request(id, EventCause.NATURAL);
                require(run.started(), "start speech fixture " + mode);
                PlayerEvents.tick();
                require(packets.stream().noneMatch(ClientboundDisguisedChatPacket.class::isInstance),
                        "speech respects lower bound");
                switch (mode) {
                    case "reset" -> {
                        PlayerMemory.clearMessages(server);
                        require(memory.messages(speaker).isEmpty() && memory.messages(other.getUUID()).isEmpty(),
                                "cleared saved messages");
                    }
                    case "optOut" -> config.set("privacy.recordChat", false).apply();
                    case "muted" -> config.set("capabilities.visitorMessages", false).apply();
                }
                PlayerEvents.tick();
                require(packets.stream().filter(ClientboundDisguisedChatPacket.class::isInstance).count()
                        == (mode.equals("scripted") ? 1 : 0), "per-visitor speech delay " + mode);
                if (mode.equals("solo")) players.remove(index);
                try {
                    PlayerEvents.tick();
                } finally {
                    if (mode.equals("solo")) players.add(index, other);
                }
                var lines = packets.stream().filter(ClientboundDisguisedChatPacket.class::isInstance)
                        .map(ClientboundDisguisedChatPacket.class::cast).map(p -> p.message().getString()).toList();
                var expected = switch (mode) {
                    case "unknown", "reset", "optOut", "solo" -> List.of("здесь");
                    case "recorded" -> List.of("Приветик!");
                    case "group" -> List.of("Всем привет!");
                    case "scripted" -> List.of("scripted");
                    default -> List.of();
                };
                require(lines.equals(expected), "delayed message policy " + mode);
            }
        } finally {
            Text.install(language);
            storage.set(PlayerMemory.TYPE, originalMemory);
            storage.set(ProfileStore.TYPE, profiles);
            PlayerEvents.stop(viewer);
            packets.clear();
        }
        System.out.println("NIGHTCHECK OK shared TAB dialogue across authors, audience, opt-out, independent script and reset");
    }

    private static void vetoes(CommandSourceStack op) throws Exception {
        var player = op.getPlayerOrException();
        var dispatcher = op.getServer().getCommands().getDispatcher();
        var runtime = EventRuntime.of(player);
        var notices = new ArrayList<EventOutcome>();
        runtime.observe(notices::add);
        int commands = 0;
        for (var id : ALL) {
            try (var config = new TestSettings()) {
                config.set("events." + id.key + ".enabled", false).set("graceDays", -1).apply();
                for (var cause : EventCause.values()) {
                    var run = runtime.request(id, cause, r -> { throw new AssertionError("bypassed veto " + id + cause); });
                    require(run.phase() == REJECTED && !run.accepted() && !runtime.has(id), "denied " + id + cause);
                }
                var paths = new ArrayList<>(variants(id));
                if (id.command != null) paths.add("horror " + id.command);
                for (String path : paths) {
                    require(dispatcher.execute(path, op) == 0, "disabled command " + path);
                    commands++;
                }
                if (id.command != null) {
                    config.set("events." + id.key + ".enabled", true).set("events." + id.key + ".manual", false).apply();
                    for (String path : paths)
                        require(dispatcher.execute(path, op) == 0, "disabled manual command " + path);
                    if (id.personal())
                        require(dispatcher.execute("horror target @s " + id.command, op) == 0, "disabled target " + id);
                }
                int count = notices.size();
                require(dispatcher.execute("horror explain " + id.key, op) == 1 && notices.size() == count,
                        "non-mutating explain " + id);
            }
        }
        require(notices.stream().allMatch(n -> n.phase() == REJECTED), "no effects on disabled commands");
        require(runtime.pacing.available(), "failed requests did not pace");
        try (var config = new TestSettings()) {
            require(dispatcher.execute("horror steps", op) == 1, "self command");
            config.set("enabled", false).apply();
            require(dispatcher.execute("horror stop", op) == 1 && !Footsteps.busy(player), "recover while disabled");
            require(dispatcher.execute("horror stop all", op) == 1, "global stop available");
        }
        System.out.println("NIGHTCHECK OK modules " + commands + " command paths denied individually");
    }

    private static void tuned(CommandSourceStack op, List<ClientboundSoundPacket> sounds) throws Exception {
        var player = op.getPlayerOrException();
        var dispatcher = op.getServer().getCommands().getDispatcher();
        try (var config = new TestSettings()) {
            config.only().set("events.steps.tuning.manualLength", 2).set("events.steps.tuning.intervalTicks", 3)
                    .set("events.steps.tuning.volume", 0.25)
                    .set("events.mimic.tuning.timeoutTicks", 2).set("events.jumpscare.tuning.designs", List.of(12))
                    .set("events.jumpscare.tuning.sound", false)
                    .set("events.watcher.tuning.reveals", List.of(0, 0, 0)).set("events.watcher.tuning.doorOneIn", 0)
                    .set("events.copy.tuning.excludedNames", List.of(player.getScoreboardName()))
                    .set("events.visitor.tuning.entries", List.of(new Tuning.Guest("NoChat", List.of("Hi")))).set("events.visitor.tuning.chat", false)
                    .set("events.tab_join.tuning.maxVisitors", 1).set("events.tab_join.tuning.minLifetimeTicks", 2)
                    .set("events.tab_join.tuning.maxLifetimeTicks", 2).apply();
            var runtime = EventRuntime.of(player);
            sounds.clear();
            var walk = runtime.request(STEPS, MANUAL);
            require(walk.started() && !runtime.request(MIMIC, MANUAL).accepted()
                    && !runtime.request(SPRINT, MANUAL).accepted(), "walk blocks echo and sprint");
            for (int i = 0; i < 3; i++) PlayerEvents.tick();
            require(sounds.size() == 1 && sounds.getFirst().getVolume() == 0.25f && runtime.has(STEPS), "custom step interval");
            PlayerEvents.tick();
            require(sounds.size() == 2 && walk.phase() == COMPLETED && !runtime.has(STEPS), "no sprint");
            var echo = runtime.request(MIMIC, MANUAL);
            require(echo.started() && !runtime.request(STEPS, MANUAL).accepted()
                    && !runtime.request(SPRINT, MANUAL).accepted(), "echo blocks walk and sprint");
            for (int i = 0; i < 4; i++) PlayerEvents.tick();
            require(echo.phase() == EXPIRED && !runtime.has(MIMIC), "bounded echo");
            require(dispatcher.execute("horror jumpscare 1", op) == 0 && dispatcher.execute("horror jumpscare pool 1", op) == 0,
                    "disabled mask stays unavailable");
            require(dispatcher.execute("horror jumpscare 12", op) == 1 && sounds.size() == 2, "silent allowed mask");
            require(dispatcher.execute("horror watcher door", op) == 0 && dispatcher.execute("horror watcher", op) == 0
                    && dispatcher.execute("horror copy", op) == 0 && !runtime.has(WATCHER), "reveal and identity filters");
            require(dispatcher.execute("horror join Alpha", op) == 1 && dispatcher.execute("horror join Beta", op) == 0,
                    "per-event visitor limit");
            var other = runtime.request(VISITOR, MANUAL);
            require(other.started() && Visitors.KEY.of(player).entries().size() == 2, "independent visitor count");
            PlayerEvents.tick();
            PlayerEvents.tick();
            require(!runtime.has(TAB_JOIN) && runtime.has(VISITOR), "independent visitor lifetime");
            require(dispatcher.execute("horror leave NoChat", op) == 1 && other.phase() == CANCELLED, "TAB dismissal");
            require(dispatcher.execute("horror join " + player.getScoreboardName(), op) == 0, "real name protection");
            require(runtime.pacing.available(), "manual effects never start personal grace");
        } finally {
            PlayerEvents.stop(player);
            sounds.clear();
        }
        System.out.println("NIGHTCHECK OK modules tuning, movement exclusion, visitor limits, design and template allowlists");
    }
}
