package com.mars.serversidehorror;

import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

import static com.mars.serversidehorror.EventId.STAGED_ATTACK;
import static com.mars.serversidehorror.SettingsCheck.require;
import static net.minecraft.world.entity.EntityTypes.*;

public final class StagedAttackCheck {
    private static java.util.List<Monster> wave(ServerPlayer p) {
        return p.level().getEntitiesOfClass(Monster.class, p.getBoundingBox().inflate(40), AttackWave::marked);
    }

    private static void reset(MimicDeathCheck.Capture client, BlockPos at) {
        var p = client.player;
        PlayerEvents.stop(p);
        wave(p).forEach(Mob::discard);
        p.snapTo(at, 0, 0);
        p.setOnGround(true);
        p.setHealth(20);
        p.setInvulnerableTime(0);
        p.damageCooldownTime = 0;
        p.removeEffect(MobEffects.POISON);
        p.setDeltaMovement(Vec3.ZERO);
        client.reason = null;
        client.packets.clear();
        ScanBudget.beginTick();
        PlayerEvents.of(p).random = RandomSource.create(891);
    }

    private static void tick(ServerPlayer p) {
        PlayerEvents.tick();
        if (p.damageCooldownTime > 0) p.damageCooldownTime--;
    }

    private static boolean watching(Mob mob) {
        return mob.getGoalSelector().getAvailableGoals().stream().anyMatch(g -> g.getGoal() instanceof AttackWave.Gaze);
    }

    private static void checkRetreat(MimicDeathCheck.Capture client, ClientboundAddEntityPacket archer,
                                     ClientboundAddEntityPacket arrow) {
        var codec = new VecDeltaCodec();
        codec.setBase(new Vec3(archer.getX(), archer.getY(), archer.getZ()));
        boolean released = false, ran = false;
        var path = new WatcherPath(client.player, WatcherOptions.ARCHER);
        for (var packet : client.packets) {
            if (packet == arrow) {
                released = true;
                require(codec.getBase().add(0, 1.62, 0).distanceTo(new Vec3(arrow.getX(), arrow.getY(), arrow.getZ())) < .01,
                        "arrow starts at the archer's eyes");
            }
            if (packet instanceof ClientboundMoveEntityPacket.PosRot move) {
                var next = move.getPositionDelta().decode(codec).endPosition();
                if (released) {
                    double step = next.distanceTo(codec.getBase());
                    require(step <= .401, "no teleport on the run to cover");
                    if (step > .3) ran = true;
                }
                codec.setBase(next);
            }
            if (packet instanceof ClientboundRemoveEntitiesPacket remove && remove.entityIds().contains(archer.getId())) {
                require(ran && path.concealed(codec.getBase()), "sprint into full cover before removal");
                return;
            }
        }
        throw new AssertionError("archer was never removed");
    }

    public static void run(CommandSourceStack op, BlockPos at) throws Exception {
        var level = op.getLevel();
        var server = level.getServer();
        var oldDifficulty = level.getDifficulty();
        var players = server.getPlayerList().getPlayers();
        var client = new MimicDeathCheck.Capture(level, new GameProfile(UUID.randomUUID(), "WaveProbe"));
        var other = new MimicDeathCheck.Capture(level, new GameProfile(UUID.randomUUID(), "Bystander"));
        var p = client.player;
        var commands = server.getCommands().getDispatcher();
        var source = op.withEntity(p);
        String attack = "horror attack";
        var monsters = new ArrayList<Mob>();
        TestSettings.operator(p, true);
        players.add(p);
        players.add(other.player);
        try (var config = new TestSettings()) {
            server.setDifficulty(Difficulty.NORMAL, true);
            p.setGameMode(GameType.SURVIVAL);
            other.player.snapTo(at.west(2), 0, 0);
            reset(client, at);
            config.isolate(STAGED_ATTACK).only("staged_attack").set("privacy.resolveTextures", false)
                    .set("events.staged_attack.oneIn", 1).apply();
            p.getFoodData().setFoodLevel(16);
            int weak = AttackWave.count(p, 0);
            p.getFoodData().setFoodLevel(20);
            p.getFoodData().setSaturation(8);
            int fed = AttackWave.count(p, 0);
            p.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
            p.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_SWORD));
            config.set("events.staged_attack.enabled", false).apply();
            p.doTick();
            require(weak >= 4 && AttackWave.count(p, 8) >= 4 && AttackWave.count(p, 0) <= 10,
                    "larger horde even in crowded areas");
            require(fed > weak && AttackWave.count(p, 0) > fed, "saturation and loadout " + weak + "/" + fed + "/" + AttackWave.count(p,0) + " armor " + p.getArmorValue());
            p.getInventory().clearContent();
            p.doTick();
            reset(client, at);
            for (var type : java.util.List.of(ZOMBIE, SKELETON, ENDERMAN)) {
                var monster = type.create(level, EntitySpawnReason.EVENT);
                monster.snapTo(at.south(9).east(monsters.size()*2), 0, 0);
                monster.setNoAi(true);
                level.addFreshEntity(monster);
                monsters.add(monster);
            }
            config.set("events.staged_attack.enabled", false).apply();
            require(commands.execute(attack, source) == 0, "attack switch");
            config.set("events.staged_attack.enabled", true).apply();
            p.setHealth(10);
            require(commands.execute(attack, source) == 0, "refuse already hurt player");
            reset(client, at);
            other.packets.clear();
            require(commands.execute("horror target WaveProbe attack", op) == 1, "targeted ambush "
                    + EventRuntime.of(p).lastFailure(STAGED_ATTACK));
            var group = wave(p);
            require(group.size() >= 4 && group.size() <= 10 && group.stream().allMatch(a ->
                    a.getZ() <= p.getZ() && level.getEntity(a.getId()) == a && !a.isNoAi()
                            && a.getTarget() == p && a.isAggressive()), "real flanking mobs target the victim " + group.stream().map(m ->
                    m.getType() + " target=" + (m.getTarget() == p) + " aggro=" + m.isAggressive()).toList());
            System.out.println("NIGHTCHECK OK flanking horde size " + group.size() + " with three nearby monsters");
            var first = group.getFirst();
            first.setTarget(other.player);
            require(first.getTarget() == p, "no retarget to a bystander");
            require(first.hurtServer(level, p.damageSources().playerAttack(p), 2)
                    && first.getHealth() < first.getMaxHealth(), "vanilla damage to real attacker");
            require(commands.execute("horror stop", source) == 1 && !EventRuntime.of(p).busy()
                    && group.stream().allMatch(m -> m.isAlive() && m.getTarget() == null && !m.isAggressive()),
                    "stop leaves survivors in the world");
            reset(client, at);
            PlayerEvents.of(p).random = new net.minecraft.world.level.levelgen.LegacyRandomSource(891) {
                private boolean first = true;
                @Override public int nextInt(int bound) {
                    if (bound > 1 && first) { first = false; return bound - 1; }
                    return super.nextInt(bound);
                }
            };
            NaturalEvents.tick(p);
            require(EventRuntime.of(p).has(STAGED_ATTACK), "isolated automatic attack");
            var live = wave(p);
            var enderman = live.stream().filter(Enderman.class::isInstance).map(Enderman.class::cast)
                    .findFirst().orElseThrow();
            // Run the server AI hooks before checking anger, including the first tick after spawning.
            for (var mob : live) mob.aiStep();
            var speed = net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED;
            double angrySpeed = enderman.getAttributeValue(speed);
            require(enderman.isCreepy() && enderman.hasBeenStaredAt() && enderman.isAngry()
                    && enderman.isAngryAt(p, level) && enderman.getTarget() == p, "real Enderman anger");
            var skeleton = live.stream().filter(AbstractSkeleton.class::isInstance).map(AbstractSkeleton.class::cast)
                    .findFirst().orElseThrow();
            skeleton.performRangedAttack(p, 1);
            require(!client.all(ClientboundAddEntityPacket.class).isEmpty(), "skeleton fires");
            p.setHealth(11);
            enderman.snapTo(at.north(), 0, 0);
            var attackGoal = enderman.getGoalSelector().getAvailableGoals().stream().map(g -> g.getGoal())
                    .filter(MeleeAttackGoal.class::isInstance).findFirst().orElseThrow();
            attackGoal.start();
            attackGoal.tick();
            require(p.getHealth() == 10, "real melee stops at five hearts " + p.getHealth());
            require(!enderman.isCreepy() && !enderman.hasBeenStaredAt() && !enderman.isAngry()
                    && enderman.getPersistentAngerTarget() == null && enderman.getAttributeValue(speed) < angrySpeed,
                    "all Enderman anger cleared immediately");
            for (var mob : live) {
                require(mob.isIgnoringBlockTriggers() && mob.getNavigation().isDone(), "safe and stopped");
                mob.setTarget(p);
                for (int i = 0; i < 10; i++) mob.aiStep();
                require(level.getEntity(mob.getId()) == mob && mob.getTarget() == null && !mob.isAggressive()
                        && !mob.isNoAi() && mob.isAlive(), "wander without reacquiring a player");
            }
            require(!enderman.isCreepy() && !enderman.isAngry() && enderman.getAttributeValue(speed) < angrySpeed,
                    "target rejection keeps the Enderman calm");
            require(!AttackWave.marked(monsters.getFirst()) && monsters.getFirst().isNoAi(), "unrelated monsters unchanged");
            tick(p);
            require(p.getHealth() == 10, "pending skeleton shots canceled");
            System.out.println("NIGHTCHECK OK real attackers, Enderman anger, immediate five-heart release and no reacquisition");
            for (int i = 0; i < 50 && !p.hasEffect(MobEffects.POISON); i++) tick(p);
            var poison = p.getEffect(MobEffects.POISON);
            require(live.stream().noneMatch(StagedAttackCheck::watching), "no gaze at invisible archer");
            require(poison != null && poison.getAmplifier() == 1 && poison.getDuration() == 100, "invisible shot delivers Poison II");
            System.out.println("NIGHTCHECK OK real attack, five hearts and five-second Poison II ticks " + poison.getDuration());
            p.setHealth(5);
            for (int i = 0; i < 60; i++) tick(p);
            require(!MimicScene.active(p), "allow all three seconds below three hearts");
            tick(p);
            require(MimicScene.active(p) && !p.hasEffect(MobEffects.POISON), "low health stages a mimic without saving poison");
            require(live.stream().allMatch(Entity::isRemoved) && wave(p).isEmpty(),
                    "staged death discards the released horde");
            for (int i = 0; i < 60; i++) tick(p);
            require(client.reason != null && !EventRuntime.of(p).busy(), "mimic completes the same attack");
            require(MimicDeath.rejoin(p), "saved login return");
            reset(client, at);
            require(commands.execute(attack, source) == 1, "start escape");
            var pursuers = wave(p);
            p.snapTo(at.west(13), 0, 0);
            p.setOnGround(true);
            for (int i = 0; i < 30; i++) tick(p);
            require(!pursuers.isEmpty() && pursuers.stream().allMatch(m -> m.isAlive() && m.getTarget() == null),
                    "fleeing leaves live non-hostile pursuers");
            require(p.hasEffect(MobEffects.POISON) && client.all(ClientboundAddEntityPacket.class).stream()
                    .filter(a -> a.getType() == ARROW).count() == 1, "flight still triggers one fallback shot");
            reset(client, at);
            require(commands.execute(attack, source) == 1, "start wall check");
            p.setHealth(10);
            for (int i = 0; i < 12; i++) tick(p);
            var launched = client.all(ClientboundAddEntityPacket.class).stream().filter(a -> a.getType() == ARROW)
                    .findFirst().orElseThrow();
            var barrier = BlockPos.containing(new Vec3(launched.getX(), launched.getY(), launched.getZ())
                    .lerp(p.getBoundingBox().getCenter(), .5));
            var previous = level.getBlockState(barrier);
            var top = level.getBlockState(barrier.above());
            try {
                // The poison shot now rises above the old single-block obstruction.
                level.setBlock(barrier.above(), net.minecraft.world.level.block.Blocks.DIAMOND_BLOCK.defaultBlockState(), 0);
                level.setBlock(barrier, net.minecraft.world.level.block.Blocks.DIAMOND_BLOCK.defaultBlockState(), 0);
                for (int i = 0; i < 25; i++) tick(p);
                require(!p.hasEffect(MobEffects.POISON) && p.getHealth() == 10 && !EventRuntime.of(p).busy()
                        && level.getBlockState(barrier).is(net.minecraft.world.level.block.Blocks.DIAMOND_BLOCK),
                        "new cover intercepts the arrow without damage");
            } finally {
                level.setBlock(barrier, previous, 0);
                level.setBlock(barrier.above(), top, 0);
            }
            reset(client, at);
            require(commands.execute(attack, source) == 1, "start dodge");
            p.setHealth(10);
            for (int i = 0; i < 12; i++) tick(p);
            var incoming = client.all(ClientboundAddEntityPacket.class).stream().filter(a -> a.getType() == ARROW)
                    .findFirst().orElseThrow();
            var side = new Vec3(incoming.getMovement().z, 0, -incoming.getMovement().x).normalize().scale(3);
            p.snapTo(p.position().add(side));
            for (int i = 0; i < 40; i++) tick(p);
            require(p.hasEffect(MobEffects.POISON) && p.getHealth() < 10
                    && client.all(ClientboundSetEntityMotionPacket.class).stream().anyMatch(packet ->
                            packet.id() == incoming.getId() && packet.movement().dot(side) > 0),
                    "guided poison arrow arcs after a sidestepping player");
            reset(client, at);
            require(commands.execute(attack, source) == 1, "start threshold");
            p.setHealth(6);
            for (int i = 0; i < 55; i++) tick(p);
            require(!MimicScene.active(p), "no instant death at three hearts");
            p.setHealth(7);
            tick(p);
            p.setHealth(6);
            for (int i = 0; i < 60; i++) tick(p);
            require(!MimicScene.active(p), "healing resets the full three seconds");
            tick(p);
            require(MimicScene.active(p) && client.all(ClientboundAddEntityPacket.class).stream()
                    .noneMatch(a -> a.getType() == ARROW), "exactly three hearts for three full seconds before shot");
            System.out.println("NIGHTCHECK OK continuous three seconds including exactly three hearts, healing resets");
            reset(client, at);
            WatcherCheck.trunks(p, at, true);
            var animal = COW.create(level, EntitySpawnReason.EVENT);
            animal.snapTo(at.east(7), 0, 0);
            animal.setNoAi(true);
            level.addFreshEntity(animal);
            monsters.add(animal);
            other.packets.clear();
            require(commands.execute(attack, source) == 1, "start Watcher branch");
            p.setHealth(10);
            var watchers = wave(p);
            int appeared = -1, fired = -1, lastStep = -1;
            ClientboundAddEntityPacket watcher = null, arrow = null;
            for (int i = 0; i < 160 && arrow == null; i++) {
                int before = client.packets.size();
                tick(p);
                if (client.packets.subList(before, client.packets.size()).stream()
                        .anyMatch(ClientboundMoveEntityPacket.PosRot.class::isInstance)) lastStep = i;
                for (var mob : watchers) mob.aiStep();
                for (var a : client.all(ClientboundAddEntityPacket.class)) {
                    if (a.getType() == PLAYER && watcher == null) { watcher = a; appeared = i; }
                    if (a.getType() == ARROW) { arrow = a; fired = i; }
                }
            }
            require(watcher != null && arrow != null, "find a Watcher before shooting");
            require(lastStep > appeared && fired - lastStep == 60,
                    "unseen archer waits exactly 60 ticks in position " + lastStep + "/" + fired);
            int archerId = watcher.getId();
            var bow = client.all(ClientboundSetEquipmentPacket.class).stream()
                    .filter(e -> e.getEntity() == archerId && e.getSlots().stream()
                            .anyMatch(s -> s.getFirst() == EquipmentSlot.MAINHAND && s.getSecond().is(Items.BOW)))
                    .findFirst().orElse(null);
            require(bow != null && fired - appeared >= 20, "archer draws a visible bow before shooting");
            var flags = client.packets.subList(client.packets.indexOf(bow) + 1, client.packets.indexOf(arrow)).stream()
                    .filter(ClientboundSetEntityDataPacket.class::isInstance).map(ClientboundSetEntityDataPacket.class::cast)
                    .filter(packet -> packet.id() == archerId).toList();
            require(flags.size() == 2 && flags.getFirst().packedItems().stream().anyMatch(flag ->
                    Byte.valueOf((byte)1).equals(flag.value()) && flags.getLast().packedItems().stream()
                            .anyMatch(clear -> clear.id() == flag.id() && Byte.valueOf((byte)0).equals(clear.value()))),
                    "use the equipped main hand, then lower it on release");
            var start = new Vec3(arrow.getX(), arrow.getY(), arrow.getZ());
            require(!watchers.isEmpty() && watchers.stream().allMatch(m -> m.isAlive() && watching(m)
                    && m.getTarget() == null && !m.isAggressive() && m.getLookAngle().dot(
                            start.subtract(m.getEyePosition()).normalize()) > .98), "entire calm horde faces the shooter " + watchers.stream().map(m ->
                            m.getType() + " alive=" + m.isAlive() + " watching=" + watching(m) + " dot="
                                    + m.getLookAngle().dot(start.subtract(m.getEyePosition()).normalize())).toList());
            require(monsters.stream().allMatch(m -> m.getTarget() == null && m.isNoAi()
                    && m.getLookAngle().dot(start.subtract(m.getEyePosition()).normalize()) > .98),
                    "nearby mobs turn without being recruited");
            require(start.distanceTo(new Vec3(watcher.getX(), watcher.getY(), watcher.getZ())) < 5,
                    "shot comes from cover");
            int afterShot = client.packets.size();
            float toward = MimicRun.yaw(start.subtract(p.getEyePosition()));
            p.setYRot(toward + 90);
            p.setXRot(0);
            for (int i = 0; i < 25; i++) tick(p);
            p.setYRot(toward);
            var screen = BlockPos.containing(p.getEyePosition().lerp(start, .5));
            var oldScreen = level.getBlockState(screen);
            require(oldScreen.isAir(), "clear view of exposed archer");
            try {
                level.setBlock(screen, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 0);
                for (int i = 0; i < 10; i++) tick(p);
            } finally {
                level.setBlock(screen, oldScreen, 0);
            }
            for (int i = 0; i < 5; i++) tick(p);
            p.setYRot(toward + 90);
            tick(p);
            p.setYRot(toward);
            for (int i = 0; i < 5; i++) tick(p);
            require(client.packets.subList(afterShot, client.packets.size()).stream()
                    .noneMatch(packet -> packet instanceof ClientboundMoveEntityPacket.PosRot
                            || packet instanceof ClientboundPlayerInfoRemovePacket)
                    && watchers.stream().allMatch(StagedAttackCheck::watching),
                    "shooter holds position after firing and through interrupted glances");
            tick(p);
            require(client.packets.subList(afterShot, client.packets.size()).stream()
                    .anyMatch(ClientboundMoveEntityPacket.PosRot.class::isInstance), "sixth visible gaze tick starts flight");
            require(!MimicScene.active(p), "no mimic while Watcher still visible");
            for (int i = 0; i < 80; i++) tick(p);
            require(!MimicScene.active(p) && p.getHealth() > 6 && p.hasEffect(MobEffects.POISON)
                    && !client.all(ClientboundPlayerInfoRemovePacket.class).isEmpty(), "noticing shooter cannot bypass low health");
            checkRetreat(client, watcher, arrow);
            p.setHealth(6);
            for (int i = 0; i < 50; i++) tick(p);
            p.removeEffect(MobEffects.POISON);
            for (int i = 0; i < 10; i++) tick(p);
            require(!MimicScene.active(p) && EventRuntime.of(p).busy(), "timer survives poison expiry");
            tick(p);
            require(MimicScene.active(p) && wave(p).isEmpty(), "low-health death clears survivors after visible shot");
            require(other.all(ClientboundSetEquipmentPacket.class).stream().noneMatch(e -> e.getEntity() == archerId)
                    && other.all(ClientboundAddEntityPacket.class).stream().noneMatch(e -> e.getId() == archerId),
                    "archer remains private");
            reset(client, at);
            require(commands.execute(attack, source) == 1, "unnoticed archer");
            p.setHealth(10);
            var idle = wave(p);
            for (int i = 0; i < 12; i++) tick(p);
            var unseen = client.all(ClientboundAddEntityPacket.class).stream().filter(a -> a.getType() == PLAYER)
                    .findFirst().orElseThrow();
            for (var mob : idle) mob.aiStep();
            require(idle.stream().allMatch(StagedAttackCheck::watching), "keep the gaze even on a delayed first AI tick");
            p.setYRot(180);
            for (int i = 0; i < 160 && client.all(ClientboundAddEntityPacket.class).stream()
                    .noneMatch(a -> a.getType() == ARROW); i++) tick(p);
            int afterUnseenShot = client.packets.size();
            int waited = 0;
            while (waited < 101 && client.all(ClientboundPlayerInfoRemovePacket.class).isEmpty()) {
                tick(p);
                waited++;
            }
            require(waited >= 80 && waited <= 100
                    && client.packets.subList(afterUnseenShot, client.packets.size()).stream()
                            .noneMatch(ClientboundMoveEntityPacket.PosRot.class::isInstance)
                    && client.all(ClientboundAddEntityPacket.class).stream().filter(a -> a.getType() == ARROW).count() == 1
                    && client.all(ClientboundRemoveEntitiesPacket.class).stream()
                            .anyMatch(remove -> remove.entityIds().contains(unseen.getId())),
                    "unnoticed shooter waits four to five seconds and expires without running or firing twice");
            require(!MimicScene.active(p) && idle.stream().allMatch(m -> m.isAlive() && !watching(m)
                    && m.getTarget() == p && m.isAggressive()), "natural expiry restarts pursuit");
            var pursuer = idle.getFirst();
            pursuer.snapTo(at.north(5), 0, 0);
            for (int i = 0; i < 6; i++) tick(p);
            require(pursuer.isAlive() && pursuer.getTarget() == p, "visible pursuer stays aggressive");
            var reloaded = new net.minecraft.world.entity.monster.zombie.Zombie(level);
            reloaded.snapTo(at.east(5), 0, 0);
            pursuer.entityTags().forEach(reloaded::addTag);
            try {
                require(level.addFreshEntity(reloaded), "reload hidden pursuer");
                reloaded.aiStep();
                require(reloaded.isRemoved(), "unloaded pursuer cannot reappear");
            } finally {
                if (!reloaded.isRemoved()) reloaded.discard();
            }
            var occluded = idle.get(1);
            occluded.snapTo(at.north(6).east(2), 0, 0);
            var wall = at.north(3).east();
            try {
                for (int y = 0; y < 3; y++)
                    level.setBlock(wall.above(y), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 0);
                for (int i = 0; i < 3; i++) tick(p);
                require(occluded.isRemoved() && pursuer.isAlive(), "opaque cover hides one attacker only");
            } finally {
                for (int y = 0; y < 3; y++)
                    level.setBlock(wall.above(y), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 0);
            }
            p.setHealth(10);
            p.damageCooldownTime = 0;
            require(p.hurtServer(level, p.damageSources().mobAttack(pursuer), 18) && p.getHealth() == 6,
                    "resumed horde can hurt down to three hearts");
            p.setYRot(0);
            tick(p);
            tick(p);
            require(pursuer.isAlive(), "do not blink out during a brief turn");
            tick(p);
            require(pursuer.isRemoved() && monsters.stream().allMatch(Mob::isAlive), "only hidden horde despawns");
            reset(client, at);
            require(commands.execute(attack, source) == 1, "early discovery");
            p.setHealth(10);
            for (int i = 0; i < lastStep + 1; i++) tick(p);
            p.setYRot(toward);
            for (int i = 0; i < 5; i++) tick(p);
            require(client.all(ClientboundAddEntityPacket.class).stream().noneMatch(a -> a.getType() == ARROW),
                    "a glance does not release the arrow");
            tick(p);
            require(client.all(ClientboundAddEntityPacket.class).stream().filter(a -> a.getType() == ARROW).count() == 1,
                    "discovery releases the arrow immediately");
            for (int i = 0; i < 35; i++) tick(p);
            require(!client.all(ClientboundPlayerInfoRemovePacket.class).isEmpty() && p.hasEffect(MobEffects.POISON),
                    "noticed archer shoots then runs to hide");
            System.out.println("NIGHTCHECK OK guided shot, discovery or 60 ticks, nearby animals, pursuit and offscreen removal");
            reset(client, at);
            require(commands.execute(attack, source) == 1, "escape above five hearts");
            var interrupted = wave(p);
            p.snapTo(at.west(13), 0, 0);
            tick(p);
            p.snapTo(at, 0, 0);
            p.setOnGround(true);
            for (int i = 0; i < 13; i++) tick(p);
            require(!interrupted.isEmpty() && interrupted.stream().allMatch(StagedAttackCheck::watching)
                    && client.all(ClientboundAddEntityPacket.class).stream().anyMatch(a -> a.getType() == PLAYER),
                    "escaping above five hearts still turns the horde toward the archer");
            p.setHealth(10);
            tick(p);
            require(interrupted.stream().allMatch(StagedAttackCheck::watching)
                    && commands.execute("horror stop", source) == 1
                    && interrupted.stream().noneMatch(StagedAttackCheck::watching)
                    && client.all(ClientboundAddEntityPacket.class).stream().noneMatch(a -> a.getType() == ARROW),
                    "stop during draw removes gaze and cancels arrow");
            System.out.println("NIGHTCHECK OK horde gaze, drawn bow, delayed discovery, sprint to cover and unseen expiry");
            reset(client, at);
            other.player.setGameMode(GameType.SURVIVAL);
            reset(other, at.west(2));
            require(commands.execute(attack, source) == 1, "first of two hordes");
            var mine = wave(p);
            require(commands.execute("horror target Bystander attack", op) == 1, "second of two hordes");
            var theirs = wave(p).stream().filter(m -> !mine.contains(m)).toList();
            require(!mine.isEmpty() && !theirs.isEmpty(), "separate mobs for both players");
            p.setHealth(10);
            tick(p);
            require(mine.stream().allMatch(Mob::isAlive), "survivors stay until death");
            p.setHealth(0);
            p.die(p.damageSources().genericKill());
            require(mine.stream().allMatch(Entity::isRemoved) && theirs.stream().allMatch(Mob::isAlive),
                    "real death after release only removes the dead player's horde");
            // Restore just the saved tags as if a member's chunk returned after its target died.
            var delayed = new net.minecraft.world.entity.monster.zombie.Zombie(level);
            delayed.snapTo(at.east(4), 0, 0);
            mine.getFirst().entityTags().forEach(delayed::addTag);
            try {
                require(level.addFreshEntity(delayed), "load a survivor after its owner died");
                delayed.aiStep();
                require(delayed.isRemoved(), "late survivor discarded before its first AI step");
            } finally {
                if (!delayed.isRemoved()) delayed.discard();
            }
            other.player.setHealth(0);
            other.player.die(other.player.damageSources().genericKill());
            require(theirs.stream().allMatch(Entity::isRemoved), "death during active pursuit clears the horde");
            require(monsters.stream().allMatch(Mob::isAlive), "local mobs untouched");
            System.out.println("NIGHTCHECK OK real and mimic deaths discard only the victim's active and released hordes");
            System.out.println("NIGHTCHECK OK melee attack, guided arrow, cover, strict three-heart threshold");
            System.out.println("NIGHTCHECK OK staged attack escape, visible shooter, no high-health mimic and timer after poison");
        } finally {
            PlayerEvents.stop(p);
            PlayerEvents.stop(other.player);
            WatcherCheck.trunks(p, at, false);
            wave(p).forEach(Mob::discard);
            monsters.forEach(Mob::discard);
            players.remove(p);
            players.remove(other.player);
            TestSettings.operator(p, false);
            server.setDifficulty(oldDifficulty, true);
        }
    }
}
