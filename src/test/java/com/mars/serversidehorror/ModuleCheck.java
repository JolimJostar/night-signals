package com.mars.serversidehorror;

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
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;

import static com.mars.serversidehorror.EventCause.*;
import static com.mars.serversidehorror.EventId.*;
import static com.mars.serversidehorror.EventOutcome.Phase.*;
import static com.mars.serversidehorror.SettingsCheck.require;

public final class ModuleCheck {
    public static void access(CommandSourceStack op, ServerPlayer guest, List<Packet<?>> packets,
                              List<ClientboundSoundPacket> sounds) throws Exception {
        var server = op.getServer();
        var commands = server.getCommands().getDispatcher();
        var issuer = op.getPlayerOrException();
        var name = guest.getGameProfile().name();
        var prefix = "horror target " + name + " ";
        var nonOp = op.withEntity(guest);
        try (var config = new TestSettings()) {
            PlayerEvents.stopAll();
            config.only("sprint", "long_night", "door_unload", "stuck_door")
                    .set("events.sprint.oneIn", 1).set("eventWhitelist", List.of(name)).apply();
            for (var root : List.of("horror", "resetMessages", "listFakeJoiner", "removeFakeJoiner"))
                require(!commands.getRoot().getChild(root).canUse(nonOp), "non-op blocked " + root);
            for (var id : ALL) if (id.operator != null)
                require(!commands.getRoot().getChild(id.operator).canUse(nonOp), "non-op alias " + id);
            for (var denied : List.of("horror help", prefix + "steps", "fakeSteps @s")) {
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
                    && removed.entityIds().size() > 1 && commands.execute(prefix + "jumpscare peripheral", op) == 0,
                    "disable immediately removes a target flash and rejects another");
            config.set("events.jumpscare.enabled", true).apply();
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

    private static List<String> aliases(EventId id) {
        return switch (id) {
            case WATCHER -> List.of("horror watcher pass", "spawnFakePlayer", "spawnFakePlayer @s Alex 32 true door");
            case STARE -> List.of("horror stare watcher");
            case STARER -> List.of("horror starer Alex peek", "spawnFakePlayer @s Alex 32 false");
            case COPY -> List.of("horror copy step");
            case TAB_JOIN -> List.of("horror join Guest", "horror join Guest 2", "horror join Guest 2 silent",
                    "horror join Guest 2 normal", "addFakeJoiner Guest");
            case VOID_LOOP, WRONG_DIMENSION, OTHER_YOU, LAST_MESSAGE -> List.of("horror " + id.command + " Guest");
            case JUMPSCARE -> List.of("horror jumpscare 1", "horror jumpscare peripheral 3",
                    "horror jumpscare distant", "horror jumpscare pool all", "particleJumpScare @s");
            case LIGHTNING -> List.of("hitPlayerLightning @s");
            case MINING -> List.of("fakeMining @s");
            case STEPS -> List.of("fakeSteps @s");
            case SPRINT -> List.of("fakeSprint @s");
            case KNOCKING -> List.of("horror knock door", "horror knock window");
            case SPLASH -> List.of("horror sound splash");
            case FIRE -> List.of("startRandomFire @s 10");
            case LEGACY_SOUND -> List.of("playScarySound @s 4");
            case BREAK_TORCHES -> List.of("breakTorches @s 1 10");
            case REPLACE_TORCHES -> List.of("replaceTorches @s 1 10");
            case LEAVES -> List.of("removeLeaves @s 10 1");
            case LONG_NIGHT -> List.of("setLongNight");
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
        var data = storage.computeIfAbsent(SavedDataHorror.TYPE);
        var before = List.copyOf(data.getPlayerMessages());
        var source = viewer.createCommandSourceStack().withPermission(
                net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER);
        try (var config = new TestSettings()) {
            Text.install(Text.parse("{\"ru\":{\"greetings\":[\"здесь\"]}}"));
            storage.set(PlayerMemory.TYPE, memory);
            storage.set(ProfileStore.TYPE, new ProfileStore(List.of(new com.mojang.authlib.GameProfile(
                    speaker, "ReplayProbe"))));
            config.set("privacy.resolveTextures", false).set("privacy.readPlayerFiles", false).set("privacy.historyLimit", 1)
                    .set("events.tab_join.tuning.replayOneIn", 1).set("events.tab_join.tuning.learnedOneIn", 1)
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
                data.setPlayerMessages(List.of("unattributed legacy line"));
                PlayerMemory.clearMessages(server);
                if (!mode.equals("unknown")) {
                    memory.append(speaker, "outside retained window");
                    memory.append(other.getUUID(), mode.equals("solo") || mode.equals("group") ? "Всем привет!" : "Приветик!");
                }
                config.only(id.key).isolate(id).set("privacy.replayChat", false).set("privacy.recordChat", true)
                        .set("capabilities.visitorMessages", true)
                        .set("events.visitor.tuning.minLifetimeTicks", mode.equals("short") ? 2 : 1000)
                        .set("events.visitor.tuning.maxLifetimeTicks", mode.equals("short") ? 2 : 1000).apply();
                var run = EventRuntime.of(viewer).request(id, EventCause.NATURAL);
                require(run.started(), "start speech fixture " + mode);
                PlayerEvents.tick();
                require(packets.stream().noneMatch(ClientboundDisguisedChatPacket.class::isInstance),
                        "speech respects lower bound");
                switch (mode) {
                    case "reset" -> require(server.getCommands().getDispatcher().execute("resetMessages", source) == 1
                            && data.getPlayerMessages().isEmpty() && memory.messages(speaker).isEmpty()
                            && memory.messages(other.getUUID()).isEmpty(), "command cleared all saved messages");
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
            data.addMessage("replacement");
            require(data.getPlayerMessages().equals(List.of("replacement")), "chat retention cap on new writes");
        } finally {
            data.setPlayerMessages(before);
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
                var paths = new ArrayList<>(aliases(id));
                if (id.command != null) paths.add("horror " + id.command);
                for (String path : paths) {
                    require(dispatcher.execute(path, op) == 0, "disabled command " + path);
                    commands++;
                }
                if (id.command != null && id.operator != null) {
                    // Exercise the real bindings with the event on and each spelling turned off alone.
                    config.set("events." + id.key + ".enabled", true);
                    for (boolean self : new boolean[]{true, false}) {
                        config.set("events." + id.key + ".selfCommand", !self)
                                .set("events." + id.key + ".operatorCommand", self).apply();
                        for (String path : paths) if (path.startsWith("horror ") == self)
                            require(dispatcher.execute(path, op) == 0, "disabled command spelling " + path);
                    }
                }
                int count = notices.size();
                require(dispatcher.execute("horror explain " + id.key, op) == 1 && notices.size() == count,
                        "non-mutating explain " + id);
            }
        }
        require(notices.stream().allMatch(n -> n.phase() == REJECTED), "no effects on disabled commands");
        require(runtime.pacing.available(), "failed requests did not pace");
        try (var config = new TestSettings()) {
            config.set("legacyCommands", false).apply();
            require(dispatcher.execute("fakeSteps @s", op) == 0 && dispatcher.execute("setLongNight", op) == 0,
                    "legacy global veto");
            require(dispatcher.execute("horror steps", op) == 1, "self control independent of aliases");
            config.set("enabled", false).apply();
            require(dispatcher.execute("horror stop", op) == 1 && !Footsteps.busy(player), "recover while disabled");
            require(dispatcher.execute("horror stop all", op) == 1, "global stop available");
            config.set("enabled", true).set("legacyCommands", true).set("events.steps.selfCommand", false).apply();
            require(dispatcher.execute("horror steps", op) == 0
                    && dispatcher.execute("fakeSteps @s", op) == 1, "operator only walk");
            PlayerEvents.stop(player);
            config.set("events.steps.selfCommand", true).set("events.steps.operatorCommand", false).apply();
            require(dispatcher.execute("fakeSteps @s", op) == 0 && dispatcher.execute("horror steps", op) == 1,
                    "self only walk");
            PlayerEvents.stop(player);
        }
        System.out.println("NIGHTCHECK OK modules " + commands + " command paths denied individually, including legacy syntax");
    }

    private static void tuned(CommandSourceStack op, List<ClientboundSoundPacket> sounds) throws Exception {
        var player = op.getPlayerOrException();
        var dispatcher = op.getServer().getCommands().getDispatcher();
        try (var config = new TestSettings()) {
            config.only().set("events.steps.tuning.manualLength", 2).set("events.steps.tuning.intervalTicks", 3)
                    .set("events.steps.tuning.volume", 0.25)
                    .set("events.mimic.tuning.timeoutTicks", 2).set("events.jumpscare.tuning.designs", List.of(3))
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
            require(echo.started() && !runtime.request(STEPS, OPERATOR).accepted()
                    && !runtime.request(SPRINT, OPERATOR).accepted(), "echo blocks walk and sprint");
            for (int i = 0; i < 4; i++) PlayerEvents.tick();
            require(echo.phase() == EXPIRED && !runtime.has(MIMIC), "bounded echo");
            require(dispatcher.execute("horror jumpscare 1", op) == 0 && dispatcher.execute("horror jumpscare pool 1", op) == 0,
                    "disabled mask stays unavailable");
            require(dispatcher.execute("horror jumpscare 3", op) == 1 && sounds.size() == 2, "silent allowed mask");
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
