package com.mars.serversidehorror;

import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

import static com.mars.serversidehorror.EventId.STARE;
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
        new ServerGamePacketListenerImpl(server, new Connection(PacketFlow.SERVERBOUND), player,
                CommonListenerCookie.createInitial(profile, false)) {
            @Override public boolean hasClientLoaded() { return true; }
            @Override public void send(Packet<?> packet) {
                if (packet instanceof ClientboundSoundPacket sound) sounds.add(sound);
            }
        };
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
        } finally {
            PlayerEvents.stop(player);
            PlayerEvents.stop(witness);
            server.getPlayerList().getPlayers().remove(player);
            for (var mob : mobs) mob.discard();
            server.setDifficulty(difficulty, true);
            witness.snapTo(at, 0, 0);
        }
    }
}
