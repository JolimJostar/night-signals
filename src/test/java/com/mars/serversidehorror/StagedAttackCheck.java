package com.mars.serversidehorror;

import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import static com.mars.serversidehorror.EventId.STAGED_ATTACK;
import static com.mars.serversidehorror.EventId.ARCHER;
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
        return mob.getGoalSelector().getAvailableGoals().stream().anyMatch(g -> g.getGoal() instanceof Horde.Gaze);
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

    private static void checkSpread(ServerPlayer p, java.util.List<Monster> group) {
        require(group.stream().noneMatch(m -> m.getType() == SPIDER || m.getType() == CAVE_SPIDER),
                "no spiders in the staged horde");
        var forward = Vec3.directionFromRotation(0, p.getYRot());
        var side = new Vec3(forward.z, 0, -forward.x);
        boolean left = false, right = false, rear = false;
        for (int i = 0; i < group.size(); i++) {
            var pos = group.get(i).position();
            var dir = pos.subtract(p.position()).multiply(1, 0, 1).normalize();
            require(dir.dot(forward) <= 1e-5, "no frontal spawns");
            left |= dir.dot(side) > .94;
            right |= dir.dot(side) < -.94;
            rear |= dir.dot(forward) < -.7;
            for (int k = 0; k < i; k++)
                require(pos.subtract(group.get(k).position()).horizontalDistanceSqr() >= 4, "separate spawn centers");
        }
        require(left && right && rear, "both flanks and rear at yaw " + p.getYRot() + " "
                + group.stream().map(m -> m.position().subtract(p.position())).toList());
    }

    private static void checkFlanks(MimicDeathCheck.Capture client, BlockPos at, CommandSourceStack source)
            throws Exception {
        var p = client.player;
        var level = p.level();
        var commands = level.getServer().getCommands().getDispatcher();
        for (int yaw : new int[]{0, 37, 90, 135, 180, -90}) {
            reset(client, at);
            p.setYRot(yaw);
            if (yaw == 37) p.setPos(p.getX() + .46, p.getY(), p.getZ() - .46);
            PlayerEvents.of(p).random = RandomSource.create(891 + yaw);
            require(commands.execute("horror attack", source) == 1, "attack at yaw " + yaw);
            checkSpread(p, wave(p));
        }
        reset(client, at);
        var wall = new ArrayList<BlockPos>();
        var stone = net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
        try {
            for (var pos : BlockPos.betweenClosed(at.east(2).north(8), at.east(2).south().above(3))) {
                require(level.isEmptyBlock(pos), "empty flank fixture");
                wall.add(pos.immutable());
                level.setBlock(pos, stone, 0);
            }
            require(commands.execute("horror attack", source) == 1, "ambush with one side blocked");
            var group = wave(p);
            require(group.size() >= 4 && group.stream().allMatch(m -> m.getX() < at.getX() + 2 && m.getZ() <= p.getZ())
                    && group.stream().anyMatch(m -> m.getX() < p.getX() - 3 && m.getZ() >= p.getZ() - 1)
                    && wall.stream().allMatch(pos -> level.getBlockState(pos) == stone),
                    "use the open flank and rear without crossing the wall");
        } finally {
            for (var pos : wall) level.setBlock(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 0);
            reset(client, at);
        }
        System.out.println("NIGHTCHECK OK both flanks and rear, six headings, two-block spacing and blocked flank");
    }

    private static float damage(ServerPlayer p, Mob mob, float raw) {
        p.setHealth(20);
        p.damageCooldownTime = 0;
        require(p.hurtServer(p.level(), p.damageSources().mobAttack(mob), raw), "test hit landed");
        return 20 - p.getHealth();
    }

    private static void checkLanding(MimicDeathCheck.Capture client, MimicDeathCheck.Capture witness,
                                     BlockPos at, CommandSourceStack source) throws Exception {
        var p = client.player;
        var commands = p.level().getServer().getCommands().getDispatcher();
        reset(client, at);
        witness.packets.clear();
        require(commands.execute("horror attack", source) == 1, "start moving horde victim");
        var group = wave(p);
        require(damage(p, group.getFirst(), 100) == 19 && p.isAlive(), "horde stops at half a heart");
        for (int i = 0; i < 60; i++) tick(p);
        require(!MimicScene.active(p), "no early mimic while moving");

        // Brief landings between jumps can consistently fall between five-tick probes.
        int elapsed = 0;
        while (!MimicScene.active(p) && elapsed < 100) {
            boolean grounded = elapsed % 15 == 2;
            p.setPos(at.getX() + .5 + elapsed * .07, at.getY() + (grounded ? 0 : .4), at.getZ() + .6);
            p.setOnGround(grounded);
            tick(p);
            elapsed++;
        }
        require(elapsed == 3 && MimicScene.active(p) && p.onGround() && p.getHealth() == 1
                && group.stream().allMatch(StagedAttackCheck::watching)
                && client.all(ClientboundPlayerCombatKillPacket.class).size() == 1
                && witness.all(ClientboundPlayerCombatKillPacket.class).isEmpty(),
                "private mimic on first safe landing at half a heart, waited " + elapsed + " ticks");
        require(commands.execute("horror stop", source) == 1 && !MimicDeath.rejoin(p),
                "stopping a landing scene clears the pending return");

        reset(client, at);
        require(commands.execute("horror attack", source) == 1, "start late landing");
        p.setHealth(1);
        p.setOnGround(false);
        for (int i = 0; i < 598; i++) tick(p);
        require(EventRuntime.of(p).has(STAGED_ATTACK) && !MimicScene.active(p), "keep trying until pursuit ends");
        p.setOnGround(true);
        tick(p);
        require(MimicScene.active(p) && client.all(ClientboundPlayerCombatKillPacket.class).size() == 1,
                "catch a landing on the last active pursuit tick");
        require(commands.execute("horror stop", source) == 1 && !MimicDeath.rejoin(p), "cancel late mimic");

        reset(client, at);
        require(commands.execute("horror attack", source) == 1, "start airborne timeout");
        p.setHealth(1);
        p.setOnGround(false);
        for (int i = 0; i < 599; i++) tick(p);
        p.setOnGround(true);
        tick(p);
        require(!EventRuntime.of(p).busy() && client.all(ClientboundPlayerCombatKillPacket.class).isEmpty()
                && !MimicDeath.rejoin(p) && p.isAlive(), "no late death or return after timeout");
        for (boolean escape : new boolean[]{false, true}) {
            reset(client, at);
            require(commands.execute("horror attack", source) == 1, "start interrupted pursuit");
            p.setHealth(1);
            p.setOnGround(false);
            for (int i = 0; i < 180; i++) tick(p);
            require(EventRuntime.of(p).has(STAGED_ATTACK), "pending late mimic");
            var pursuers = wave(p);
            if (escape) p.snapTo(at.west(48), 0, 0);
            else pursuers.forEach(Mob::discard);
            p.setOnGround(true);
            tick(p);
            require(!EventRuntime.of(p).busy() && !MimicDeath.rejoin(p)
                    && client.all(ClientboundPlayerCombatKillPacket.class).isEmpty(),
                    "escape or defeat wins over a pending mimic");
            pursuers.forEach(Mob::discard);
        }
        reset(client, at);
        System.out.println("NIGHTCHECK OK half-heart mimic catches a brief landing through tick 599 and stops at 600");
    }

    private static void checkAttackTerrain(MimicDeathCheck.Capture client, BlockPos at, CommandSourceStack source)
            throws Exception {
        var p = client.player;
        var level = p.level();
        var commands = level.getServer().getCommands().getDispatcher();
        reset(client, at);
        var edge = at.east(4).south(4);
        require(level.isEmptyBlock(edge), "clear lava fixture");
        try {
            for (var hazard : java.util.List.of(Blocks.LAVA, Blocks.LAVA_CAULDRON)) {
                ScanBudget.beginTick();
                level.setBlock(edge, hazard.defaultBlockState(), Block.UPDATE_NONE);
                require(commands.execute("horror attack", source) == 0 && wave(p).isEmpty()
                        && !EventRuntime.of(p).busy(), "lava prevents horde before any spawn");
            }
            level.setBlock(edge, Blocks.AIR.defaultBlockState(), Block.UPDATE_NONE);
            ScanBudget.beginTick();
            p.setHealth(3);
            require(commands.execute("horror attack", source) == 1, "start below five hearts");
            var pursuers = wave(p);
            level.setBlock(edge, Blocks.LAVA_CAULDRON.defaultBlockState(), Block.UPDATE_NONE);
            for (int i = 0; i < 240; i++) tick(p);
            require(!MimicScene.active(p) && EventRuntime.of(p).has(STAGED_ATTACK)
                    && pursuers.stream().allMatch(m -> m.getTarget() == p)
                    && level.getBlockState(edge).is(Blocks.LAVA_CAULDRON), "blocked mimic leaves pursuit intact");
            level.setBlock(edge, Blocks.AIR.defaultBlockState(), Block.UPDATE_NONE);
            tick(p);
            require(MimicScene.active(p), "retry after lava clears beyond the old deadline");
            require(commands.execute("horror stop", source) == 1 && !MimicDeath.rejoin(p), "cancel retry");
        } finally {
            level.setBlock(edge, Blocks.AIR.defaultBlockState(), Block.UPDATE_NONE);
            reset(client, at);
        }
        System.out.println("NIGHTCHECK OK lava admission and delayed horde mimic after 12 seconds");
    }

    private static void checkCliff(MimicDeathCheck.Capture client, BlockPos at, CommandSourceStack source,
                                   EventId event) throws Exception {
        var p = client.player;
        var level = p.level();
        var commands = level.getServer().getCommands().getDispatcher();
        var cmd = event == ARCHER ? "horror archer" : "horror attack";
        var platform = at.above(12);
        var gap = platform.east(4).south(4).below();
        var placed = new ArrayList<BlockPos>();
        try {
            reset(client, platform);
            for (var pos : BlockPos.betweenClosed(platform.offset(-6,-1,-6), platform.offset(6,-1,6))) {
                if (pos.equals(gap)) continue;
                require(level.isEmptyBlock(pos), "clear platform fixture");
                level.setBlock(pos, Blocks.STONE.defaultBlockState(), Block.UPDATE_NONE);
                placed.add(pos.immutable());
            }
            for (int i = 0; i < 5; i++) require(level.isEmptyBlock(gap.below(i)), "real drop beside route");
            for (var cause : java.util.List.of(EventCause.MANUAL, EventCause.NATURAL))
                require(EventPolicy.blocked(Settings.current(), event, cause, "minecraft:the_end", Long.MAX_VALUE) != null,
                        "End blocks " + event + " " + cause);
            require(level.isEmptyBlock(gap.above()), "clear cauldron fixture");
            level.setBlock(gap.above(), Blocks.LAVA_CAULDRON.defaultBlockState(), Block.UPDATE_NONE);
            placed.add(gap.above());
            require(commands.execute(cmd, source) == 0 && !EventRuntime.of(p).busy(), "reject lava near cliff");
            level.setBlock(gap.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_NONE);
            ScanBudget.beginTick();
            p.setHealth(1);
            p.setOnGround(false);
            require(commands.execute(cmd, source) == 1, "accept low airborne victim near a cliff " + event);
            for (int i = 0; i < 260; i++) tick(p);
            require(EventRuntime.of(p).has(event) && !MimicScene.active(p), "still retrying " + event);
            if (event == ARCHER) require(client.all(ClientboundAddEntityPacket.class).stream()
                    .anyMatch(e -> e.getType() == ARROW), "low health still allows the archer to fire");
            p.setOnGround(true);
            tick(p);
            require(MimicScene.active(p) && level.isEmptyBlock(gap) && p.getHealth() == 1
                    && client.all(ClientboundPlayerCombatKillPacket.class).size() == 1,
                    "nearby drop allows a supported route " + event);
            require(commands.execute("horror stop", source) == 1 && !MimicDeath.rejoin(p), "cancel cliff scene");
            System.out.println("NIGHTCHECK OK supported cliff route after 13 seconds " + event);
        } finally {
            reset(client, at);
            for (var pos : placed) level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_NONE);
        }
    }

    private static void checkGoldFloor(MimicDeathCheck.Capture client, BlockPos at, TestSettings config,
                                       CommandSourceStack source, Mob ordinary) throws Exception {
        var p = client.player;
        // Take real vanilla hits from an ordinary monster to establish the reference values.
        p.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.GOLDEN_HELMET));
        p.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.GOLDEN_CHESTPLATE));
        p.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.GOLDEN_LEGGINGS));
        p.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.GOLDEN_BOOTS));
        p.doTick();
        float goldMelee = damage(p, ordinary, 3);
        float goldArrow = damage(p, ordinary, 4);
        float goldHeavy = damage(p, ordinary, 9);
        require(p.getArmorValue() == 11 && Math.abs(goldMelee - 1.86f) < .001f
                && Math.abs(goldArrow - 2.56f) < .001f, "unenchanted gold reference");

        p.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.NETHERITE_HELMET));
        p.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.NETHERITE_CHESTPLATE));
        p.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.NETHERITE_LEGGINGS));
        p.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.NETHERITE_BOOTS));
        p.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.NETHERITE_SWORD));
        var protection = p.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.PROTECTION);
        for (var slot : java.util.List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET))
            p.getItemBySlot(slot).enchant(protection, 4);
        p.doTick();
        reset(client, at);
        config.set("events.staged_attack.enabled", true).apply();
        var commands = p.level().getServer().getCommands().getDispatcher();
        require(commands.execute("horror attack", source) == 1, "armored ambush");
        var group = wave(p);
        checkSpread(p, group);
        var melee = group.stream().filter(Zombie.class::isInstance).findFirst().orElseThrow();
        var archer = group.stream().filter(m -> m.getMainHandItem().is(Items.BOW))
                .map(AbstractSkeleton.class::cast).findFirst().orElseThrow();
        for (var mob : group) {
            var held = mob.getMainHandItem();
            boolean standard = mob.getType() == WITHER_SKELETON ? held.is(Items.STONE_SWORD)
                    : mob instanceof AbstractSkeleton ? held.is(Items.BOW) : held.isEmpty();
            require(standard && !held.isEnchanted() && mob.getOffhandItem().isEmpty()
                    && mob.getArmorValue() == mob.getAttributeBaseValue(Attributes.ARMOR),
                    "only standard equipment against Protection IV netherite " + mob.getType());
        }

        melee.tick();
        melee.snapTo(at.north(), 0, 0);
        var goal = melee.getGoalSelector().getAvailableGoals().stream().map(g -> g.getGoal())
                .filter(MeleeAttackGoal.class::isInstance).findFirst().orElseThrow();
        goal.start();
        goal.tick();
        require(Math.abs(20 - p.getHealth() - goldMelee) < .001f, "melee against netherite " + p.getHealth());
        float before = p.getHealth();
        require(!p.hurtServer(p.level(), p.damageSources().mobAttack(melee), 3) && p.getHealth() == before,
                "equal hits preserve hurt immunity");
        p.setHealth(20);
        p.damageCooldownTime = 0;
        archer.performRangedAttack(p, 1);
        for (int i = 0; i < 10; i++) tick(p);
        require(Math.abs(20 - p.getHealth() - goldArrow) < .001f, "arrow against netherite " + p.getHealth());
        require(Math.abs(damage(p, melee, 9) - goldHeavy) < .001f, "floor follows hit strength");
        require(damage(p, ordinary, 9) < goldHeavy / 2, "ordinary attackers still respect netherite");
        p.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 100));
        require(Math.abs(damage(p, melee, 3) - goldMelee * .8f) < .001f, "Resistance still applies once");
        p.removeEffect(MobEffects.RESISTANCE);
        p.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
        p.startUsingItem(net.minecraft.world.InteractionHand.OFF_HAND);
        for (int i = 0; i < 8; i++) p.doTick();
        melee.snapTo(at.south(), 180, 0);
        p.damageCooldownTime = 0;
        before = p.getHealth();
        p.hurtServer(p.level(), p.damageSources().mobAttack(melee), 3);
        require(p.getHealth() == before && p.getOffhandItem().getDamageValue() > 0, "shield blocks gold minimum");
        p.stopUsingItem();
        p.damageCooldownTime = 0;
        p.setHealth(2);
        require(p.hurtServer(p.level(), p.damageSources().mobAttack(melee), 9) && p.getHealth() == 1
                && p.isAlive(), "half-heart protection wins over gold damage");
        p.getInventory().clearContent();
        p.setHealth(20);
        p.doTick();
        require(damage(p, melee, 3) == 3, "unarmored player keeps full damage");
        require(commands.execute("horror stop", source) == 1, "end armored ambush");
        reset(client, at);
        System.out.println("NIGHTCHECK OK gold damage floor, plain horde, enchanted netherite melee and bow, half-heart cap");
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
        String attack = "horror attack", archer = "horror archer";
        var monsters = new ArrayList<Mob>();
        var operator = op.getPlayerOrException();
        var original = operator.position();
        operator.snapTo(at.west(48), operator.getYRot(), operator.getXRot());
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
            require(commands.execute(attack, source) == 0 && commands.execute("horror target WaveProbe attack", op) == 0, "attack switch");
            checkGoldFloor(client, at, config, source, monsters.getFirst());
            var spider = SPIDER.create(level, EntitySpawnReason.EVENT);
            spider.snapTo(at.south(9).west(3), 0, 0);
            spider.setNoAi(true);
            require(level.addFreshEntity(spider), "nearby spider fixture");
            try {
                checkFlanks(client, at, source);
                require(spider.isAlive() && !AttackWave.marked(spider), "nearby spider left alone");
                System.out.println("NIGHTCHECK OK staged hordes exclude spiders even near a spider");
            } finally {
                spider.discard();
            }
            checkLanding(client, other, at, source);
            checkAttackTerrain(client, at, source);
            checkCliff(client, at, source, STAGED_ATTACK);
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
            checkSpread(p, live);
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
            p.setHealth(5);
            enderman.snapTo(at.north(), 0, 0);
            var attackGoal = enderman.getGoalSelector().getAvailableGoals().stream().map(g -> g.getGoal())
                    .filter(MeleeAttackGoal.class::isInstance).findFirst().orElseThrow();
            attackGoal.start();
            attackGoal.tick();
            require(p.getHealth() == 1 && enderman.isAngry() && enderman.getTarget() == p,
                    "melee protects the last half heart without releasing the horde " + p.getHealth());
            var arrows = client.all(ClientboundAddEntityPacket.class).stream().filter(a -> a.getType() == ARROW).toList();
            skeleton.performRangedAttack(p, 1);
            tick(p);
            require(arrows.size() == 1 && client.all(ClientboundAddEntityPacket.class).stream()
                            .filter(a -> a.getType() == ARROW).count() == 1
                    && client.all(ClientboundRemoveEntitiesPacket.class).stream()
                            .anyMatch(packet -> packet.entityIds().contains(arrows.getFirst().getId())),
                    "no follow-up or in-flight arrow at half a heart");
            for (int i = 1; i < 60; i++) {
                if (i == 28) {
                    require(p.getHealth() == 1, "hold at half a heart");
                    p.getFoodData().setFoodLevel(20);
                    p.getFoodData().setSaturation(8);
                    for (int food = 0; food < 10; food++) p.getFoodData().tick(p);
                    require(p.getHealth() > 1, "vanilla saturation healed the player");
                    enderman.snapTo(at.north(), 0, 0);
                }
                tick(p);
                // Give the real melee goal its cooldown ticks even with the fixture's world time fixed.
                attackGoal.tick();
                for (var mob : live) {
                    mob.tickCount++;
                    mob.aiStep();
                }
                require(p.isAlive() && p.getHealth() >= 1, "no lethal horde hit");
            }
            require(skeleton.distanceToSqr(p) > 4, "the bow user keeps its usual range at low health");
            require(p.getHealth() == 1 && live.stream().allMatch(m -> m.isAlive() && m.getTarget() == p
                    && m.isIgnoringBlockTriggers()) && enderman.isAngry(),
                    "saturation prompts another nonlethal hit during ordinary combat " + p.getHealth());
            require(!AttackWave.marked(monsters.getFirst()) && monsters.getFirst().isNoAi(), "unrelated monsters unchanged");
            System.out.println("NIGHTCHECK OK half-heart floor, saturation, normal bow range and pending arrow cancellation");
            require(!MimicScene.active(p) && !p.hasEffect(MobEffects.POISON), "three seconds without a shooter");
            var blocked = live.stream().filter(m -> m != enderman && m != skeleton).findFirst().orElseThrow();
            enderman.snapTo(at.west(2).north(2), -90, 0);
            skeleton.snapTo(at.south(2), 180, 0);
            blocked.snapTo(at.south(4).west(), 0, 0);
            for (var actor : java.util.List.of(enderman, skeleton, blocked)) {
                actor.setDeltaMovement(Vec3.ZERO);
                actor.setOnGround(true);
            }
            tick(p);
            require(MimicScene.active(p) && live.stream().allMatch(StagedAttackCheck::watching),
                    "the survivors watch the mimic instead of disappearing");
            require(!enderman.isCreepy() && !enderman.hasBeenStaredAt() && !enderman.isAngry()
                    && enderman.getPersistentAngerTarget() == null && enderman.getAttributeValue(speed) < angrySpeed
                    && live.stream().allMatch(m -> m.getTarget() == null && !m.isAggressive()),
                    "clear anger and release targets at the mimic handoff");
            var killer = client.all(ClientboundAddEntityPacket.class).stream().filter(a -> a.getType() == PLAYER)
                    .findFirst().orElseThrow();
            var codec = new VecDeltaCodec();
            var spawn = new Vec3(killer.getX(), killer.getY(), killer.getZ());
            codec.setBase(spawn);
            var obstacle = at.south(4).west(2);
            var barrierBlock = net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
            require(level.isEmptyBlock(obstacle), "clear retreat fixture");
            var initial = enderman.position();
            var front = skeleton.position();
            var trapped = blocked.position();
            try {
                level.setBlock(obstacle, barrierBlock, 0);
                for (int i = 0; i < 59; i++) {
                    tick(p);
                    for (var actor : java.util.List.of(enderman, skeleton, blocked)) {
                        actor.tickCount++;
                        actor.aiStep();
                    }
                    if (i == 5) require(!blocked.broadcastToPlayer(p) && blocked.broadcastToPlayer(other.player)
                            && skeleton.broadcastToPlayer(p), "only victim loses sight of trapped survivor");
                    if (i == 15) require(Math.abs(front.x - skeleton.getX()) >= 3
                            && skeleton.broadcastToPlayer(p), "clear center within 0.8 seconds " + skeleton.position().subtract(front));
                }
                require(initial.distanceTo(enderman.position()) < .3 && skeleton.getZ() > front.z
                        && skeleton.broadcastToPlayer(p), "rear stays in place while front moves aside");
                require(blocked.position().distanceTo(trapped) < .3 && level.getBlockState(obstacle) == barrierBlock,
                        "blocked retreat holds position and leaves wall intact");
            } finally {
                level.setBlock(obstacle, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 0);
            }
            System.out.println("NIGHTCHECK OK survivors clear six by six view in 16 ticks, private fallback and intact wall");
            for (var move : client.all(ClientboundMoveEntityPacket.PosRot.class))
                codec.setBase(move.getPositionDelta().decode(codec).endPosition());
            var eyes = codec.getBase().add(0, p.getEyeHeight(), 0);
            require(spawn.distanceTo(codec.getBase()) > 1 && live.stream().allMatch(m -> m.isAlive() && watching(m)
                    && m.getTarget() == null && m.getLookAngle().dot(eyes.subtract(m.getEyePosition()).normalize()) > .98),
                    "every survivor follows the moving killer to the last tick");
            other.player.snapTo(at.west(64), 0, 0);
            tick(p);
            require(client.reason != null && !EventRuntime.of(p).busy() && live.stream().allMatch(Mob::isAlive),
                    "disconnect request alone does not remove survivors");
            EventCatalog.disconnected(p);
            require(live.stream().allMatch(Entity::isRemoved) && wave(p).isEmpty(), "alone on disconnect");
            require(MimicDeath.rejoin(p), "saved login return");
            System.out.println("NIGHTCHECK OK horde tracks moving mimic until actual disconnect, no observers");
            reset(client, at);
            require(commands.execute(attack, source) == 1, "start interrupted scene");
            var stalled = wave(p).getFirst();
            stalled.snapTo(at.south(4), 180, 0);
            p.setHealth(6);
            for (int i = 0; i < 61; i++) tick(p);
            require(MimicScene.active(p), "scene started before camera check");
            for (int i = 0; i < 16; i++) tick(p);
            require(!stalled.broadcastToPlayer(p) && stalled.broadcastToPlayer(other.player),
                    "stationary obstruction hidden only for the victim");
            require(commands.execute("horror stop", source) == 1 && stalled.broadcastToPlayer(p)
                    && stalled.isAlive() && !watching(stalled) && !MimicDeath.rejoin(p),
                    "cancel restores normal visibility without removing the monster");
            System.out.println("NIGHTCHECK OK interrupted mimic restores private tracking");
            reset(client, at);
            require(commands.execute(attack, source) == 1, "start ranged pressure");
            var shooters = wave(p);
            var bowUser = shooters.stream().filter(AbstractSkeleton.class::isInstance).map(AbstractSkeleton.class::cast)
                    .findFirst().orElseThrow();
            p.setHealth(2);
            p.addEffect(new net.minecraft.world.effect.MobEffectInstance(MobEffects.ABSORPTION, 200));
            require(p.getAbsorptionAmount() == 4, "four points of absorption");
            tick(p);
            bowUser.performRangedAttack(p, 1);
            for (int i = 0; i < 10; i++) tick(p);
            require(p.getHealth() == 2 && p.getAbsorptionAmount() == 0, "skeleton spends absorption first");
            p.damageCooldownTime = 0;
            bowUser.performRangedAttack(p, 1);
            for (int i = 0; i < 10; i++) tick(p);
            require(p.getHealth() == 1 && p.isAlive(), "skeleton cannot finish the player");
            p.removeEffect(MobEffects.ABSORPTION);
            p.heal(7);
            tick(p);
            require(shooters.stream().allMatch(m -> m.getTarget() == p), "healing above three hearts keeps pursuit");
            require(commands.execute("horror stop", source) == 1
                    && shooters.stream().allMatch(m -> m.getTarget() == null && !m.isAggressive()),
                    "manual stop also releases the pursuing horde");
            System.out.println("NIGHTCHECK OK skeleton half-heart floor, absorption, healing and manual release");
            reset(client, at);
            require(commands.execute(attack, source) == 1, "start escape");
            var pursuers = wave(p);
            var nearest = pursuers.getFirst();
            for (var mob : pursuers) mob.snapTo(at, 0, 0);
            nearest.snapTo(at.west(2), 0, 0);
            p.snapTo(at.west(37), 0, 0);
            p.setOnGround(true);
            tick(p);
            require(nearest.distanceToSqr(p) == 35 * 35 && pursuers.stream().allMatch(m -> m.getTarget() == p),
                    "one monster exactly 35 blocks away keeps the entire horde engaged beyond the origin");
            nearest.snapTo(at.west(20), 0, 0);
            p.snapTo(at.west(50), 0, 0);
            tick(p);
            require(EventRuntime.of(p).has(STAGED_ATTACK), "nearest pursuer moves the escape boundary");
            p.snapTo(at.west(37), 0, 0);
            nearest.snapTo(at.west(2), 0, 0);
            p.setPos(p.getX() - .01, p.getY(), p.getZ());
            tick(p);
            require(!pursuers.isEmpty() && pursuers.stream().allMatch(m -> m.isAlive() && m.getTarget() == null),
                    "fleeing leaves live non-hostile pursuers");
            require(!p.hasEffect(MobEffects.POISON) && !EventRuntime.of(p).busy()
                    && client.all(ClientboundAddEntityPacket.class).stream().noneMatch(a -> a.getType() == ARROW
                            || a.getType() == PLAYER), "flight ends the attack without an archer");
            pursuers.forEach(Mob::discard);
            reset(client, at);
            require(commands.execute(attack, source) == 1, "start tracking");
            var trackers = wave(p);
            var archerMob = trackers.stream().filter(AbstractSkeleton.class::isInstance)
                    .map(AbstractSkeleton.class::cast).findFirst().orElseThrow();
            // Use a walking zombie so the faster Enderman cannot round the wall during the sight check.
            var walker = trackers.stream().filter(Zombie.class::isInstance).findFirst().orElseThrow();
            archerMob.snapTo(at.north(2), 90, 0);
            walker.snapTo(at.south(2), 90, 0);
            var wallBlocks = new ArrayList<BlockPos>();
            var stone = net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
            try {
                for (var pos : BlockPos.betweenClosed(at.west(6).north(5), at.west(6).south(5).above(3))) {
                    require(level.isEmptyBlock(pos), "empty tracking fixture");
                    wallBlocks.add(pos.immutable());
                    level.setBlock(pos, stone, 0);
                }
                int ticks = 0;
                for (var destination : java.util.List.of(at.west(13), at.west(24).south(3), at.west(19).north(3))) {
                    p.snapTo(destination, 0, 0);
                    p.setOnGround(true);
                    if (ticks == 24) p.setHealth(6);
                    for (var mob : java.util.List.of(archerMob, walker)) mob.setTarget(null);
                    for (int i = 0; i < 12; i++) {
                        tick(p);
                        ticks++;
                        for (var mob : java.util.List.of(archerMob, walker)) {
                            mob.tickCount++;
                            mob.aiStep();
                            require(mob.getTarget() == p && !mob.hasLineOfSight(p),
                                    "pursuit restores the target without line of sight");
                        }
                    }
                    for (var mob : java.util.List.of(archerMob, walker)) {
                        require(destination.equals(mob.getNavigation().getTargetPos())
                                && !mob.getNavigation().isDone(), "follow new hidden position " + destination
                                + " " + mob.getType() + " " + mob.getNavigation().getTargetPos());
                    }
                    archerMob.performRangedAttack(p, 1);
                }
                require(p.getHealth() == 6 && client.all(ClientboundAddEntityPacket.class).stream()
                        .noneMatch(a -> a.getType() == ARROW) && wallBlocks.stream().allMatch(b -> level.getBlockState(b) == stone),
                        "cover blocks attacks and remains intact");
                p.setHealth(20);
                for (; ticks < 599; ticks++) tick(p);
                require(EventRuntime.of(p).has(STAGED_ATTACK) && trackers.stream().allMatch(m -> m.getTarget() == p),
                        "lost sight and recovery do not reset or end the chase");
                tick(p);
                require(!EventRuntime.of(p).busy() && trackers.stream().allMatch(m -> m.getTarget() == null
                        && !m.isAggressive() && m.getNavigation().isDone()), "release after exactly 600 ticks");
            } finally {
                for (var pos : wallBlocks) level.setBlock(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 0);
            }
            System.out.println("NIGHTCHECK OK nearest living member at 35 blocks, hidden tracking, intact cover and 600 ticks");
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
                    .noneMatch(a -> a.getType() == ARROW), "exactly three hearts for three full seconds");
            System.out.println("NIGHTCHECK OK continuous three seconds including exactly three hearts, healing resets");
            var crowd = wave(p);
            for (var mob : crowd) mob.aiStep();
            require(!crowd.isEmpty() && crowd.stream().allMatch(StagedAttackCheck::watching),
                    "gaze survives a delayed first AI step");
            other.player.setGameMode(GameType.SURVIVAL);
            reset(other, at);
            other.player.setYRot(180);
            var witness = new MimicDeathCheck.Capture(level, new GameProfile(UUID.randomUUID(), "Witness"));
            witness.player.snapTo(at, 180, 0);
            var survivor = crowd.stream().filter(AbstractSkeleton.class::isInstance)
                    .map(AbstractSkeleton.class::cast).findFirst().orElseThrow();
            var occluded = crowd.stream().filter(m -> m != survivor).findFirst().orElseThrow();
            survivor.snapTo(at.north(5), 0, 0);
            occluded.snapTo(at.north(6).east(2), 0, 0);
            var wall = at.north(3).east();
            players.add(witness.player);
            try {
                for (int i = 0; i < 60; i++) tick(p);
                EventCatalog.disconnected(p);
                require(survivor.isAlive() && occluded.isAlive() && !watching(survivor)
                        && Horde.lingering(survivor), "visible survivors restore targeting on disconnect");
                players.remove(p); // The disconnect callback runs just before vanilla removes the victim.
                level.players().add(other.player);
                try {
                    survivor.getRandom().setSeed(11);
                    for (int i = 0; i < 120 && survivor.getTarget() == null; i++) {
                        survivor.tickCount++;
                        survivor.aiStep();
                    }
                    require(survivor.getTarget() == other.player && survivor.isIgnoringBlockTriggers(),
                            "vanilla skeleton targeting resumes with block protection");
                    survivor.performRangedAttack(other.player, 1);
                    for (int i = 0; i < 6; i++) tick(other.player);
                    require(other.player.getHealth() < 20 && !other.player.hasEffect(MobEffects.POISON),
                            "witness takes ordinary skeleton damage after the owner leaves");
                } finally {
                    level.players().remove(other.player);
                }
                for (int y = 0; y < 3; y++)
                    level.setBlock(wall.above(y), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 0);
                tick(p);
                require(occluded.isRemoved() && survivor.isAlive(), "opaque cover hides only one monster");
                other.player.setYRot(0);
                tick(p);
                require(survivor.isAlive(), "second witness keeps the survivor in view");
                witness.player.setYRot(0);
                tick(p);
                require(survivor.isRemoved() && monsters.stream().allMatch(Mob::isAlive),
                        "last observer turns away, only the unseen survivor despawns");
            } finally {
                if (!players.contains(p)) players.add(p);
                players.remove(witness.player);
                PlayerEvents.stop(witness.player);
                for (int y = 0; y < 3; y++)
                    level.setBlock(wall.above(y), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 0);
            }
            require(MimicDeath.rejoin(p), "second saved return");
            System.out.println("NIGHTCHECK OK normal targeting, two witnesses, opaque cover and immediate offscreen cleanup");
            reset(client, at);
            config.isolate(ARCHER).only("archer").set("events.archer.enabled", false)
                    .set("events.archer.oneIn", 1).apply();
            NaturalEvents.tick(p);
            require(!EventRuntime.of(p).has(ARCHER) && commands.execute(archer, source) == 0
                    && commands.execute("horror target WaveProbe archer", op) == 0, "archer switch");
            config.set("events.archer.enabled", true).apply();
            checkCliff(client, at, source, ARCHER);
            reset(client, at);
            require(commands.execute(archer, source) == 1, "blocked archer mimic");
            p.setHealth(1);
            p.setOnGround(false);
            for (int i = 0; i < 550; i++) tick(p);
            p.setOnGround(true);
            tick(p);
            require(!EventRuntime.of(p).busy() && !MimicDeath.rejoin(p)
                    && client.all(ClientboundPlayerCombatKillPacket.class).isEmpty(), "archer retries expire");
            reset(client, at);
            NaturalEvents.tick(p);
            require(EventRuntime.of(p).has(ARCHER) && wave(p).isEmpty(), "isolated automatic archer");
            for (int i = 0; i < 50 && !p.hasEffect(MobEffects.POISON); i++) tick(p);
            var poison = p.getEffect(MobEffects.POISON);
            require(poison != null && poison.getAmplifier() == 1 && poison.getDuration() == 100, "invisible shot delivers Poison II");
            System.out.println("NIGHTCHECK OK independent archer, five-second Poison II ticks " + poison.getDuration());
            reset(client, at);
            require(commands.execute(archer, source) == 1, "start wall check");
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
            require(commands.execute(archer, source) == 1, "start dodge");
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
            WatcherCheck.trunks(p, at, true);
            var animal = COW.create(level, EntitySpawnReason.EVENT);
            animal.snapTo(at.east(7), 0, 0);
            animal.setNoAi(true);
            level.addFreshEntity(animal);
            monsters.add(animal);
            other.packets.clear();
            require(commands.execute("horror target WaveProbe archer", op) == 1, "targeted archer");
            p.setHealth(10);
            int appeared = -1, fired = -1, lastStep = -1;
            ClientboundAddEntityPacket watcher = null, arrow = null;
            for (int i = 0; i < 160 && arrow == null; i++) {
                int before = client.packets.size();
                tick(p);
                if (client.packets.subList(before, client.packets.size()).stream()
                        .anyMatch(ClientboundMoveEntityPacket.PosRot.class::isInstance)) lastStep = i;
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
            require(wave(p).isEmpty(), "archer never enlists a horde");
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
                            || packet instanceof ClientboundPlayerInfoRemovePacket),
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
            require(MimicScene.active(p) && wave(p).isEmpty(), "independent archer hands off to mimic");
            require(other.all(ClientboundSetEquipmentPacket.class).stream().noneMatch(e -> e.getEntity() == archerId)
                    && other.all(ClientboundAddEntityPacket.class).stream().noneMatch(e -> e.getId() == archerId),
                    "archer remains private");
            reset(client, at);
            require(commands.execute(archer, source) == 1, "unnoticed archer");
            p.setHealth(10);
            for (int i = 0; i < 12; i++) tick(p);
            var unseen = client.all(ClientboundAddEntityPacket.class).stream().filter(a -> a.getType() == PLAYER)
                    .findFirst().orElseThrow();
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
            require(!MimicScene.active(p) && wave(p).isEmpty(), "natural expiry starts no pursuit");
            reset(client, at);
            require(commands.execute(archer, source) == 1, "early discovery");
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
            System.out.println("NIGHTCHECK OK guided shot, discovery or 60 ticks, nearby animals and no horde");
            reset(client, at);
            require(commands.execute(archer, source) == 1, "interrupt archer");
            for (int i = 0; i < 13; i++) tick(p);
            require(commands.execute("horror stop", source) == 1
                    && !client.all(ClientboundPlayerInfoRemovePacket.class).isEmpty()
                    && client.all(ClientboundAddEntityPacket.class).stream().noneMatch(a -> a.getType() == ARROW),
                    "stop during draw removes archer and cancels arrow");
            System.out.println("NIGHTCHECK OK drawn bow, delayed discovery, sprint to cover and unseen expiry");
            reset(client, at);
            config.isolate(STAGED_ATTACK).only("staged_attack").apply();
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
            require(mine.stream().allMatch(Mob::isAlive), "real death screen keeps survivors");
            other.player.snapTo(at.west(64), 0, 0);
            EventCatalog.disconnected(p);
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
            EventCatalog.disconnected(other.player);
            require(theirs.stream().allMatch(Entity::isRemoved), "death during active pursuit clears the horde");
            require(monsters.stream().allMatch(Mob::isAlive), "local mobs untouched");
            System.out.println("NIGHTCHECK OK real and mimic deaths retire only the victim's active and released hordes");
            System.out.println("NIGHTCHECK OK melee attack, guided arrow, cover, strict three-heart threshold");
            System.out.println("NIGHTCHECK OK separate attack and visible shooter, no high-health mimic and timer after poison");
        } finally {
            PlayerEvents.stop(p);
            PlayerEvents.stop(other.player);
            WatcherCheck.trunks(p, at, false);
            wave(p).forEach(Mob::discard);
            monsters.forEach(Mob::discard);
            players.remove(p);
            players.remove(other.player);
            operator.snapTo(original);
            TestSettings.operator(p, false);
            server.setDifficulty(oldDifficulty, true);
        }
    }
}
