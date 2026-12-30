package com.mars.serversidehorror;

import com.mojang.authlib.GameProfile;
import io.netty.channel.ChannelFutureListener;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.VecDeltaCodec;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

import static com.mars.serversidehorror.EventId.STARE;
import static com.mars.serversidehorror.EventId.WATCHER;
import static com.mars.serversidehorror.SettingsCheck.require;

public final class StareCheck {
    private static Mob spawn(ServerLevel level, List<Mob> mobs, EntityType<? extends Mob> type, BlockPos at) {
        var mob = type.create(level, EntitySpawnReason.COMMAND);
        mob.snapTo(at, 0, 0);
        mob.setOnGround(true);
        require(level.addFreshEntity(mob), "spawn " + type);
        mobs.add(mob);
        return mob;
    }

    private static void advance(List<Mob> mobs, int ticks) {
        for (int i = 0; i < ticks; i++) {
            PlayerEvents.tick();
            for (var mob : mobs) if (mob.isAlive()) mob.aiStep();
        }
    }

    // With a fixed duration the first ticket chooses the ending. Exercise both sides of 10%.
    private static RandomSource ticket(int value) {
        for (int i = 0; i < 10000; i++)
            if (RandomSource.create(i).nextInt(100) == value) return RandomSource.create(i);
        throw new AssertionError("Missing ticket " + value);
    }

    public static void run(CommandSourceStack op, BlockPos at) throws Exception {
        var level = op.getLevel();
        var server = op.getServer();
        var witness = op.getPlayerOrException();
        var profile = new GameProfile(UUID.randomUUID(), "StareTarget");
        var player = new ServerPlayer(server, level, profile, ClientInformation.createDefault());
        var sounds = new ArrayList<ClientboundSoundPacket>();
        var packets = new ArrayList<Packet<?>>();
        new ServerGamePacketListenerImpl(server, new Connection(PacketFlow.SERVERBOUND), player,
                CommonListenerCookie.createInitial(profile, false)) {
            @Override public boolean hasClientLoaded() { return true; }
            @Override public void send(Packet<?> packet, ChannelFutureListener listener) { send(packet); }
            @Override public void send(Packet<?> packet) {
                packets.add(packet);
                if (packet instanceof ClientboundSoundPacket sound) sounds.add(sound);
            }
        };
        TestSettings.operator(player, true);
        server.getPlayerList().getPlayers().add(player);
        var command = op.withEntity(player);
        var dispatcher = server.getCommands().getDispatcher();
        var mobs = new ArrayList<Mob>();
        var difficulty = level.getDifficulty();
        try (var config = new TestSettings()) {
            server.setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
            player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            PlayerEvents.stop(witness);
            player.snapTo(at, 0, 0);
            witness.snapTo(at.east(1), 0, 0);
            config.isolate(STARE).only("stare").set("events.stare.oneIn", 1)
                    .set("events.stare.tuning.minStareTicks", 120)
                    .set("events.stare.tuning.maxStareTicks", 120).apply();
            var options = STARE.options(Tuning.Stare.class);
            require(options.followingGazePercent() == 10 && options.radius() == 32 && options.minMobs() == 3,
                    "stare defaults");
            var attacker = spawn(level, mobs, EntityTypes.SKELETON, at.south(3));
            var cow = spawn(level, mobs, EntityTypes.COW, at.south(4).west(2));
            var outside = spawn(level, mobs, EntityTypes.PIG, at.east(33));
            var inert = spawn(level, mobs, EntityTypes.SHEEP, at.north(2));
            inert.setNoAi(true);
            var primed = (net.minecraft.world.entity.monster.Creeper)spawn(level, mobs, EntityTypes.CREEPER, at.west(4));
            primed.ignite();
            require(dispatcher.execute("horror stare", command) == 0 && mobs.stream().noneMatch(MobStare::participating),
                    "no partial freeze below minimum");
            var pig = spawn(level, mobs, EntityTypes.PIG, at.south(4).east(2));
            var group = List.of(attacker, cow, pig);
            pig.setSilent(true);
            attacker.setTarget(player);
            require(player.hurtServer(level, level.damageSources().mobAttack(attacker), 2), "combat before stare");
            var runtime = EventRuntime.of(player);
            var outcomes = new ArrayList<EventOutcome>();
            runtime.observe(outcomes::add);
            PlayerEvents.of(player).random = ticket(9);
            require(dispatcher.execute("horror stare", command) == 1 && group.stream().allMatch(MobStare::participating)
                    && !MobStare.participating(outside) && !MobStare.participating(inert) && !MobStare.participating(primed),
                    "eligible group in combat");
            require(dispatcher.execute("horror stare", op) == 0 && dispatcher.execute("horror stare", command) == 0,
                    "neither witness nor owner can steal or restart the group");
            PlayerEvents.stop(witness);
            var pos = attacker.position();
            sounds.clear();
            cow.playAmbientSound();
            advance(group, 15);
            require(attacker.getLookAngle().z < -0.98 && attacker.getTarget() == player, "mob facing and aggro");
            player.snapTo(at.east(2), 0, 0);
            advance(group, 10);
            require(attacker.getLookAngle().x > 0.45, "tracks lateral movement");
            player.snapTo(at, 0, 0);
            float health = attacker.getHealth();
            require(attacker.hurtServer(level, level.damageSources().playerAttack(witness), 4)
                    && attacker.getHealth() < health, "other player can hit during stare");
            require(pig.hurtServer(level, level.damageSources().playerAttack(player), 100) && !pig.isAlive(),
                    "participant can die");
            advance(group, 34);
            require(attacker.position().distanceTo(pos) < 0.001 && MobStare.participating(attacker)
                    && !MobStare.participating(pig) && attacker.getLookAngle().z < -0.98 && sounds.isEmpty(),
                    "hit, death and knockback leave surviving mobs silent and still");
            advance(group, 15);
            Vec3 gaze = attacker.getLookAngle();
            require(Math.abs(gaze.x) > 0.6 && gaze.z < 0 && cow.getLookAngle().x * gaze.x > 0,
                    "ticket 9 selects a shared spot behind one shoulder");
            player.snapTo(at.west(3), 150, 0);
            advance(group, 45);
            require(attacker.getLookAngle().distanceTo(gaze) < 0.001 && MobStare.participating(cow)
                    && runtime.has(STARE), "fixed gaze through tick 119");
            PlayerEvents.tick();
            require(mobs.stream().noneMatch(MobStare::participating) && !runtime.has(STARE)
                    && !attacker.isNoAi() && !cow.isSilent() && pig.isSilent() && inert.isNoAi()
                    && outcomes.getLast().phase() == EventOutcome.Phase.COMPLETED, "release on tick 120");
            cow.playAmbientSound();
            require(!sounds.isEmpty(), "ordinary sounds return");
            System.out.println("NIGHTCHECK OK stare combat, silence, shared fixed gaze and simultaneous release");

            player.snapTo(at, 0, 0);
            var sheep = spawn(level, mobs, EntityTypes.SHEEP, at.east(3));
            var slime = (net.minecraft.world.entity.monster.cubemob.Slime)spawn(level, mobs, EntityTypes.SLIME, at);
            slime.setSize(4, true);
            var enderman = (net.minecraft.world.entity.monster.Enderman)spawn(level, mobs, EntityTypes.ENDERMAN, at.east(6));
            spawn(level, mobs, EntityTypes.SHULKER, at.west(6));
            PlayerEvents.of(player).random = ticket(10);
            require(dispatcher.execute("horror stare", command) == 1, "restart after release");
            player.setInvulnerableTime(0);
            float startHp = player.getHealth();
            slime.playerTouch(player);
            require(player.getHealth() == startHp && MobStare.participating(slime), "contact damage suspended");
            var original = enderman.position();
            enderman.hurtServer(level, level.damageSources().generic(), 1);
            require(enderman.position().equals(original) && MobStare.participating(enderman), "no evasive teleport");
            advance(List.of(attacker, cow, sheep), 105);
            require(attacker.getLookAngle().z < -0.98, "ticket 10 keeps normal ending");
            require(dispatcher.execute("horror stop", command) == 1 && mobs.stream().noneMatch(MobStare::participating),
                    "manual stop frees the group");
            slime.playerTouch(player);
            require(player.getHealth() < startHp, "slime contact damage restored");
            NaturalEvents.tick(player);
            require(MobStare.participating(cow) && EventRuntime.of(player).has(STARE), "natural start in combat");
            config.set("events.stare.enabled", false).apply();
            PlayerEvents.tick();
            require(mobs.stream().noneMatch(MobStare::participating) && dispatcher.execute("horror stare", command) == 0,
                    "disable releases and vetoes");
            config.set("events.stare.enabled", true).apply();
            require(dispatcher.execute("horror stare", op) == 1, "second viewer can claim released mobs");
            PlayerEvents.stop(witness);
            require(mobs.stream().noneMatch(MobStare::participating), "session teardown");
            System.out.println("NIGHTCHECK OK stare probability boundary, natural route, isolation and cleanup");
            chain(command, witness, at, List.of(attacker, cow, sheep), packets);
        } finally {
            PlayerEvents.stop(player);
            PlayerEvents.stop(witness);
            server.getPlayerList().getPlayers().remove(player);
            TestSettings.operator(player, false);
            for (var mob : mobs) mob.discard();
            server.setDifficulty(difficulty, true);
            witness.snapTo(at, 0, 0);
        }
    }

    private static void chain(CommandSourceStack command, ServerPlayer witness, BlockPos at, List<Mob> group,
                              List<Packet<?>> packets) throws Exception {
        var owner = command.getPlayerOrException();
        var server = owner.level().getServer();
        var dispatcher = server.getCommands().getDispatcher();
        var bystander = new ArrayList<Packet<?>>();
        var original = witness.connection;
        new ServerGamePacketListenerImpl(server, new Connection(PacketFlow.SERVERBOUND), witness,
                CommonListenerCookie.createInitial(witness.getGameProfile(), false)) {
            @Override public void send(Packet<?> packet, ChannelFutureListener listener) { send(packet); }
            @Override public void send(Packet<?> packet) { bystander.add(packet); }
        };
        try (var config = new TestSettings()) {
            config.only("stare").set("events.stare.oneIn", 1).set("events.stare.tuning.followingGazePercent", 100)
                    .set("events.stare.tuning.minStareTicks", 160).set("events.stare.tuning.maxStareTicks", 160)
                    .set("events.watcher.tuning.doorOneIn", 1)
                    .set("privacy.resolveTextures", false).apply();
            var path = new WatcherPath(owner, WATCHER.options(WatcherOptions.class));
            var tester = owner.createCommandSourceStack().withPermission(LevelBasedPermissionSet.GAMEMASTER);
            for (String test : List.of("empty", "off", "manual", "natural", "veto", "forced", "noCover",
                    "normal", "disabled", "doorsOnly", "stop", "previewStop")) {
                boolean forced = test.equals("forced") || test.equals("noCover") || test.equals("previewStop");
                PlayerEvents.stop(owner);
                owner.snapTo(at, 0, 0);
                WatcherCheck.trunks(owner, at, !test.equals("empty") && !test.equals("noCover"));
                config.set("natural", !forced)
                        .set("events.watcher.enabled", !test.equals("off"))
                        .set("pacing.gazeWatcher", !forced && !test.equals("disabled") && !test.equals("veto"))
                        .set("events.watcher.tuning.reveals", test.equals("doorsOnly") ? List.of(0, 1, 0) : List.of(1, 99, 0))
                        .set("events.stare.tuning.followingGazePercent", forced || test.equals("normal") ? 0 : 100).apply();
                var state = PlayerEvents.of(owner);
                state.random = RandomSource.create(838);
                var outcomes = new ArrayList<EventOutcome>();
                state.runtime.observe(outcomes::add);
                packets.clear();
                bystander.clear();
                boolean natural = test.equals("natural") || test.equals("veto");
                if (test.equals("off") || test.equals("forced")) {
                    config.set("events.watcher.selfCommand", test.equals("off")).apply();
                    require(dispatcher.execute("horror stare watcher", tester) == 0 && !state.runtime.has(STARE)
                            && group.stream().noneMatch(MobStare::participating), "watcher veto before freeze");
                    config.set("events.watcher.selfCommand", true).apply();
                    packets.clear();
                }
                if (natural) NaturalEvents.tick(owner);
                else if (forced) require(dispatcher.execute("horror stare watcher", tester) == 1
                        && STARE.options(Tuning.Stare.class).followingGazePercent() == 0, "one-shot manual override");
                else require(dispatcher.execute("horror stare", command) == 1, "manual chain start");
                advance(group, 79);
                require(state.runtime.has(STARE) && !state.runtime.has(WATCHER)
                        && group.getFirst().getLookAngle().z < -0.98, "no early reveal " + test);
                if (test.equals("stop") || test.equals("previewStop")) {
                    PlayerEvents.stop(owner);
                    advance(List.of(), 120);
                    require(packets.stream().noneMatch(ClientboundAddEntityPacket.class::isInstance), "no late spawn");
                    continue;
                }
                advance(group, 1);
                if (test.equals("noCover")) {
                    require(packets.stream().filter(ClientboundSystemChatPacket.class::isInstance).count() == 1
                            && bystander.stream().noneMatch(ClientboundSystemChatPacket.class::isInstance),
                            "preview failure reason to issuer only");
                }
                if (!test.equals("manual") && !test.equals("natural") && !test.equals("forced")) {
                    WatcherCheck.trunks(owner, at, true);
                    advance(group, 79);
                    require(!state.runtime.has(WATCHER) && packets.stream().noneMatch(ClientboundAddEntityPacket.class::isInstance)
                            && state.runtime.has(STARE), "no late retries " + test);
                    var look = group.getFirst().getLookAngle();
                    require(test.equals("normal") ? look.z < -0.98 : Math.abs(look.x) > 0.6, "fallback " + test);
                    continue;
                }
                var spawn = packets.stream().filter(ClientboundAddEntityPacket.class::isInstance)
                        .map(ClientboundAddEntityPacket.class::cast).findFirst().orElseThrow();
                var start = new Vec3(spawn.getX(), spawn.getY(), spawn.getZ());
                require(path.concealed(start) && state.runtime.has(WATCHER) && outcomes.stream().filter(o ->
                        o.id() == WATCHER && o.phase() == EventOutcome.Phase.STARTED &&
                        o.cause() == (natural ? EventCause.GAZE : EventCause.MANUAL)).count() == 1, "one hidden start");
                var codec = new VecDeltaCodec();
                codec.setBase(start);
                advance(group, 79);
                for (var packet : packets) if (packet instanceof ClientboundMoveEntityPacket.PosRot move)
                    codec.setBase(move.getPositionDelta().decode(codec).endPosition());
                var stand = codec.getBase();
                var eyes = stand.add(0, 1.62, 0);
                var offset = stand.subtract(owner.position());
                double degrees = Math.toDegrees(Math.acos(offset.z / offset.horizontalDistance()));
                require(degrees >= 100 && degrees <= 160 && offset.length() >= 20 && offset.length() <= 50
                        && path.eyesVisible(stand) && !stand.equals(start), "walk into view behind shoulder");
                for (var mob : group) require(mob.getLookAngle().dot(eyes.subtract(mob.getEyePosition()).normalize()) > 0.999,
                        "mobs converge on the actual watcher");
                PlayerEvents.tick();
                require(!state.runtime.has(STARE) && state.runtime.has(WATCHER)
                        && group.stream().noneMatch(MobStare::participating), "independent lifetime after release");
                owner.setYRot((float)Math.toDegrees(Math.atan2(-offset.x, offset.z)));
                advance(List.of(), 90);
                require(!state.runtime.has(WATCHER) && packets.stream().anyMatch(ClientboundRemoveEntitiesPacket.class::isInstance),
                        "spotting the watcher triggers normal escape");
                require(packets.stream().noneMatch(ClientboundSoundPacket.class::isInstance)
                        && bystander.stream().noneMatch(p -> p instanceof ClientboundAddEntityPacket ||
                        p instanceof ClientboundMoveEntityPacket || p instanceof ClientboundSoundPacket),
                        "silent owner-only watcher");
            }
            System.out.println("NIGHTCHECK OK /horror stare watcher forced gaze, manual gates, no cover and stop");
            System.out.println("NIGHTCHECK OK following gaze chain, fallback, privacy, synchronized release and escape");
        } finally {
            witness.connection = original;
            PlayerEvents.stop(owner);
            WatcherCheck.trunks(owner, at, false);
        }
    }
}
