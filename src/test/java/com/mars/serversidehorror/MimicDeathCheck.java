package com.mars.serversidehorror;

import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.NameAndId;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.ProblemReporter;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.Vec3;
import org.geysermc.geyser.api.GeyserApi;

import static com.mars.serversidehorror.EventId.MIMIC_DEATH;
import static com.mars.serversidehorror.SettingsCheck.require;

public final class MimicDeathCheck {
    static final class Capture extends ServerGamePacketListenerImpl {
        final List<Packet<?>> packets = new ArrayList<>();
        Component reason;
        Capture(ServerLevel level, GameProfile profile) {
            super(level.getServer(), new Connection(PacketFlow.SERVERBOUND),
                    new ServerPlayer(level.getServer(), level, profile, ClientInformation.createDefault()),
                    CommonListenerCookie.createInitial(profile, false));
        }
        @Override public boolean hasClientLoaded() { return true; }
        @Override public void send(Packet<?> packet) { packets.add(packet); }
        @Override public void disconnect(Component message) { reason = message; }
        <T> List<T> all(Class<T> type) {
            return packets.stream().filter(type::isInstance).map(type::cast).toList();
        }
    }

    private static final class Rolls extends net.minecraft.world.level.levelgen.LegacyRandomSource {
        int attempts;
        Rolls() { super(976); }
        @Override public int nextInt(int bound) {
            if (bound == 20) return ++attempts == 3 ? 0 : 19;
            return super.nextInt(bound);
        }
    }

    private static void ticks(ServerPlayer player, int count) {
        for (int i = 0; i < count; i++) NaturalEvents.tick(player);
    }

    private static boolean localizedKick(Component reason) {
        return reason != null && reason.getContents() instanceof TranslatableContents translation
                && translation.getKey().equals("multiplayer.disconnect.duplicate_login")
                && reason.getString().equals("You logged in from another location");
    }

    private static void lowHealth(ServerPlayer player) {
        var rolls = new Rolls();
        PlayerEvents.of(player).random = rolls;
        require(MIMIC_DEATH.rule().natural() && MIMIC_DEATH.rule().oneIn() == 20, "automatic 5% default");
        require(MIMIC_DEATH.options(Tuning.LowHealth.class).maxHealth() == 6, "three hearts by default");
        // Recover before the first roll. Any number of healthy ticks shortens the next wait just once.
        player.setHealth(2);
        ticks(player, 60);
        player.setHealth(7);
        ticks(player, 100);
        require(rolls.attempts == 0, "three seconds exactly and recovery before roll");

        player.setHealth(2);
        ticks(player, 20);
        player.setHealth(6);
        ticks(player, 20);
        require(rolls.attempts == 0, "fresh two-second timer after recovery");
        ticks(player, 1);
        require(rolls.attempts == 1 && !MimicScene.active(player), "partial healing counts, roll on tick 41");
        player.setHealth(1);
        ticks(player, 240);
        require(rolls.attempts == 1, "no reroll while low or after further injury");

        player.setHealth(7);
        ticks(player, 1);
        player.setHealth(6);
        ticks(player, 20);
        require(rolls.attempts == 1, "one second exactly");
        ticks(player, 1);
        require(rolls.attempts == 2 && !MimicScene.active(player), "roll on tick 21");
        player.setHealth(7);
        ticks(player, 1);
        player.setHealth(4);
        ticks(player, 20);
        require(rolls.attempts == 2, "minimum wait stays one second");
        player.setOnGround(false);
        ticks(player, 1);
        require(rolls.attempts == 2, "wait for knockback to end");
        player.setOnGround(true);
        ticks(player, 1);
        require(rolls.attempts == 3 && MimicScene.active(player), "third roll succeeds on landing");
        System.out.println("NIGHTCHECK OK mimic death 5% after 3, 2, 1 seconds, one roll per episode");
    }

    private static Vec3 position(ClientboundAddEntityPacket spawn) {
        return new Vec3(spawn.getX(), spawn.getY(), spawn.getZ());
    }

    private static void checkRun(Capture client, int stacks) {
        var spawns = client.all(ClientboundAddEntityPacket.class);
        var mimic = spawns.getFirst();
        var forward = Vec3.directionFromRotation(0, client.player.getYRot());
        var offset = position(mimic).subtract(client.player.position());
        require(offset.dot(forward) < 0 && offset.length() > 2
                && offset.normalize().dot(Vec3.directionFromRotation(0, mimic.getYRot())) < -.99,
                "strike from behind or to the side facing victim");
        var targets = new java.util.HashMap<Integer, ClientboundAddEntityPacket>();
        var origin = client.player.getEyePosition().add(0, -.3f, 0);
        for (var spawn : spawns) if (spawn.getType() == EntityTypes.ITEM) {
            var velocity = spawn.getMovement();
            require(position(spawn).distanceTo(origin) < .001 && Math.abs(velocity.y - .2) < .001
                    && velocity.horizontalDistance() <= .501, "vanilla death scatter starts at the victim");
            targets.put(spawn.getId(), spawn);
        }
        require(targets.size() == stacks, "one private item per stack");
        if (stacks > 30) {
            require(targets.values().stream().anyMatch(d -> d.getMovement().dot(forward) < -.1)
                    && targets.values().stream().anyMatch(d -> d.getMovement().dot(forward) > .1),
                    "scatter both behind and ahead");
        }
        var codec = new VecDeltaCodec();
        codec.setBase(position(mimic));
        int strides = 0;
        int firstPickup = -1;
        for (var packet : client.packets) {
            if (packet instanceof ClientboundMoveEntityPacket.PosRot move) {
                var next = move.getPositionDelta().decode(codec).endPosition();
                var delta = next.subtract(codec.getBase());
                require(delta.length() > 0 && delta.length() < .29
                        && delta.normalize().dot(Vec3.directionFromRotation(0, move.getYRot())) > .99,
                        "grounded stride and heading " + delta);
                codec.setBase(next);
                strides++;
            } else if (packet instanceof ClientboundTakeItemEntityPacket take) {
                if (firstPickup < 0) firstPickup = strides;
                var drop = targets.remove(take.getItemId());
                require(take.getPlayerId() == mimic.getId() && drop != null && drop.getMovement().dot(forward) > 0,
                        "pickup belongs to one forward drop");
            }
        }
        require(strides > 0 && strides < 38 && codec.getBase().subtract(client.player.position()).normalize()
                .dot(forward) > .9, "short run finishes in view regardless of inventory");
        if (stacks > 30) {
            require(!targets.isEmpty() && targets.size() < stacks, "nearby subset collected");
            require(firstPickup > 0 && firstPickup < strides, "collect a drop between strides");
        }
        var heads = client.all(ClientboundRotateHeadPacket.class);
        var turns = client.all(ClientboundMoveEntityPacket.Rot.class);
        require(!turns.isEmpty() && !heads.isEmpty(), "stationary turn");
        var gaze = Vec3.directionFromRotation(turns.getLast().getXRot(), heads.getLast().getYHeadRot());
        var eyes = codec.getBase().add(0, client.player.getEyeHeight(), 0);
        require(gaze.dot(client.player.getEyePosition().subtract(eyes).normalize()) > .999,
                "final gaze fixed on camera");
    }

    public static void run(CommandSourceStack op, BlockPos at) throws Exception {
        var level = op.getLevel();
        var server = level.getServer();
        var players = server.getPlayerList().getPlayers();
        var profile = new GameProfile(UUID.randomUUID(), "MimicProbe");
        var client = new Capture(level, profile);
        var witness = new Capture(level, new GameProfile(UUID.randomUUID(), "OtherProbe"));
        var p = client.player;
        var commands = server.getCommands().getDispatcher();
        var source = op.withEntity(p);
        var edge = at.east(3);
        TestSettings.operator(p, true);
        players.add(p);
        players.add(witness.player);
        try (var config = new TestSettings()) {
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            p.snapTo(at, 0, 0);
            p.setOnGround(true);
            witness.player.snapTo(at.west(2), 0, 0);
            var probe = new ItemEntity(level, p.getX() + 1.40, p.getY(), p.getZ(),
                    new ItemStack(Items.GOLD_INGOT), 0, 0, 0);
            require(MimicDrops.withinReach(p, probe), "overlap at the edge of vanilla pickup reach");
            probe.setPos(p.getX() + 1.45, p.getY(), p.getZ());
            require(!MimicDrops.withinReach(p, probe), "outside vanilla pickup reach");
            probe.setPos(p.getX(), p.getY() - 1, p.getZ());
            require(!MimicDrops.withinReach(p, probe), "no pickup one block below");
            var command = "horror mimicdeath";
            config.isolate(MIMIC_DEATH).set("graceDays", -1).apply();
            require(commands.execute(command, source) == 0, "healthy rejected");
            p.setHealth(4);
            config.set("events.mimic_death.enabled", false).apply();
            require(commands.execute(command, source) == 0, "mimic disabled");
            config.set("events.mimic_death.enabled", true).apply();
            var carried = new ItemStack(Items.AMETHYST_SHARD, 12);
            p.inventoryMenu.setCarried(carried);
            require(commands.execute(command, source) == 0 && p.inventoryMenu.getCarried() == carried
                    && !MimicDeath.rejoin(p), "never stage a death or leave a return with items on the cursor");
            p.inventoryMenu.setCarried(ItemStack.EMPTY);
            level.setBlock(edge, Blocks.LAVA.defaultBlockState(), Block.UPDATE_NONE);
            require(commands.execute(command, source) == 0, "nearby lava");
            level.setBlock(edge, Blocks.AIR.defaultBlockState(), Block.UPDATE_NONE);
            for (int i=1;i<=3;i++) level.setBlock(edge.below(i), Blocks.AIR.defaultBlockState(), Block.UPDATE_NONE);
            require(commands.execute(command, source) == 0, "void column");
            for (int i=1;i<=3;i++) level.setBlock(edge.below(i), Blocks.STONE.defaultBlockState(), Block.UPDATE_NONE);
            client.packets.clear();
            require(commands.execute(command, source) == 1 && MimicScene.active(p), "forced mimic " + EventRuntime.of(p).lastFailure(MIMIC_DEATH) + " at " + p.position() + " ground " + p.onGround());
            for (int i = 0; i < 59; i++) PlayerEvents.tick();
            checkRun(client, 0);
            require(commands.execute("horror stop", source) == 1 && !MimicScene.active(p)
                    && !MimicDeath.rejoin(p) && client.all(ClientboundContainerClosePacket.class).size()==1
                    && client.all(ClientboundPlayerInfoRemovePacket.class).size()==1, "stop dismisses death and cancels return");
            witness.packets.clear();
            var wall = List.of(at.north(), at.west(2), at.east(2));
            try {
                for (var pos : wall) level.setBlock(pos, Blocks.STONE.defaultBlockState(), Block.UPDATE_NONE);
                require(commands.execute(command, source) == 0, "no frontal fallback with all approaches blocked");
                level.setBlock(at.east(2), Blocks.AIR.defaultBlockState(), Block.UPDATE_NONE);
                client.packets.clear();
                require(commands.execute(command, source) == 1, "one side open");
                var start = position(client.all(ClientboundAddEntityPacket.class).getFirst());
                require(start.x > p.getX() + 2 && start.z <= p.getZ(), "only clear side selected");
                level.setBlock(at.east(2), Blocks.STONE.defaultBlockState(), Block.UPDATE_NONE);
                for (int i = 0; i < 6; i++) PlayerEvents.tick();
                require(!MimicScene.active(p) && !MimicDeath.rejoin(p) && client.reason == null
                        && client.all(ClientboundPlayerInfoRemovePacket.class).size() == 1
                        && level.getBlockState(at.east(2)).is(Blocks.STONE), "new obstacle cancels cleanly");
            } finally {
                for (var pos : wall) level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_NONE);
            }
            for (int i = 0; i < p.getInventory().getContainerSize(); i++)
                p.getInventory().setItem(i, new ItemStack(Items.GOLD_INGOT));
            p.snapTo(at, 37, 0);
            p.setOnGround(true);
            client.packets.clear();
            PlayerEvents.of(p).random = RandomSource.create(384);
            require(commands.execute(command, source) == 1, "full inventory run " + EventRuntime.of(p).lastFailure(MIMIC_DEATH));
            for (int i = 0; i < 10; i++) PlayerEvents.tick();
            require(client.all(ClientboundTakeItemEntityPacket.class).isEmpty(), "no pickup while airborne");
            for (int i = 10; i < 39; i++) PlayerEvents.tick();
            require(client.all(ClientboundMoveEntityPacket.Rot.class).isEmpty(), "no early stare");
            for (int i = 39; i < 50; i++) PlayerEvents.tick();
            int turns = client.all(ClientboundRotateHeadPacket.class).size();
            for (int i = 50; i < 59; i++) PlayerEvents.tick();
            require(client.all(ClientboundRotateHeadPacket.class).size() == turns, "hold eye contact until kick");
            checkRun(client, p.getInventory().getContainerSize());
            require(client.reason == null && witness.packets.isEmpty(), "private sprint before disconnect");
            PlayerEvents.stop(p);
            var removed = client.all(ClientboundRemoveEntitiesPacket.class);
            require(client.all(ClientboundAddEntityPacket.class).stream()
                    .allMatch(packet -> removed.stream().anyMatch(r -> r.entityIds().contains(packet.getId()))),
                    "cancel removes avatar and all private drops, including picked-up items");
            for (int i = 0; i < p.getInventory().getContainerSize(); i++)
                require(p.getInventory().getItem(i).is(Items.GOLD_INGOT)
                        && p.getInventory().getItem(i).getCount() == 1, "real slot untouched on cancellation " + i);
            p.getInventory().clearContent();
            p.snapTo(at, 0, 0);
            p.setOnGround(true);
            System.out.println("NIGHTCHECK OK mimic side entry, route obstruction and vanilla scatter, partial pickup between strides and final stare");
            var strikes = java.util.Map.of(Items.IRON_AXE, SoundEvents.PLAYER_ATTACK_STRONG,
                    Items.CROSSBOW, SoundEvents.CROSSBOW_SHOOT,
                    Items.MACE, SoundEvents.MACE_SMASH_GROUND, Items.TRIDENT, SoundEvents.TRIDENT_HIT,
                    Items.WOODEN_SPEAR, SoundEvents.SPEAR_WOOD_HIT.value(), Items.IRON_SPEAR, SoundEvents.SPEAR_HIT.value());
            witness.packets.clear();
            for (var strike : strikes.entrySet()) {
                p.getInventory().setItem(22, new ItemStack(strike.getKey()));
                client.packets.clear();
                require(commands.execute(command, source) == 1, "weapon scene");
                var sounds = client.all(ClientboundSoundPacket.class).stream().map(x -> x.getSound().value()).toList();
                boolean ranged = strike.getKey() == Items.CROSSBOW;
                require(sounds.equals(ranged ? List.of(strike.getValue(), SoundEvents.ARROW_HIT, SoundEvents.PLAYER_DEATH)
                        : List.of(strike.getValue(), SoundEvents.PLAYER_DEATH)), "weapon cue " + strike.getKey());
                PlayerEvents.stop(p);
            }
            var bow = new ItemStack(Items.BOW);
            bow.set(DataComponents.CUSTOM_NAME, Component.literal("Forbidden Bow"));
            p.getInventory().setItem(22, bow);
            client.packets.clear();
            require(commands.execute(command, source) == 1, "bow-only inventory still permits a mimic");
            var impact = client.all(ClientboundSoundPacket.class).stream().map(x -> x.getSound().value()).toList();
            require((impact.equals(List.of(SoundEvents.PLAYER_ATTACK_SWEEP, SoundEvents.PLAYER_DEATH))
                    || impact.equals(List.of(SoundEvents.PLAYER_ATTACK_STRONG, SoundEvents.PLAYER_DEATH)))
                    && !client.all(ClientboundPlayerCombatKillPacket.class).getFirst().message().getString().contains("Forbidden Bow")
                    && p.getInventory().getItem(22).is(Items.BOW), "mimic leaves the bow alone and strikes in melee");
            PlayerEvents.stop(p);
            require(witness.packets.isEmpty(), "weapon sounds stay private");
            var sword = new ItemStack(Items.DIAMOND_SWORD);
            sword.set(DataComponents.CUSTOM_NAME, Component.literal("Last Light"));
            var display = VisualGear.display(sword);
            require(display != sword && !display.has(DataComponents.CUSTOM_NAME)
                    && sword.has(DataComponents.CUSTOM_NAME) && VisualGear.display(carried).getCount() == 12,
                    "visual copies preserve counts and omit private item data");
            p.getInventory().setItem(22, sword);
            p.getInventory().setItem(0, new ItemStack(Items.GOLD_INGOT, 11));
            p.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
            p.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
            p.getEnderChestInventory().setItem(3, new ItemStack(Items.DIAMOND, 3));
            p.giveExperiencePoints(329);
            p.getFoodData().setFoodLevel(12);
            p.getFoodData().setSaturation(2);
            var rng = RandomSource.create(976);
            PlayerEvents.of(p).random = rng;
            for (int i=0;i<60;i++) {
                require(MimicScene.weapon(List.of(bow, sword), rng).is(Items.DIAMOND_SWORD),
                        "bow cannot compete with an eligible inventory weapon");
                var weapon = MimicScene.weapon(List.of(bow, new ItemStack(Items.NETHERITE_AXE)), rng);
                require(!weapon.is(Items.NETHERITE_AXE) && !weapon.is(Items.NETHERITE_SWORD)
                        && (weapon.is(net.minecraft.tags.ItemTags.SWORDS)
                        || weapon.is(net.minecraft.tags.ItemTags.AXES)), "fallback weapon");
            }
            System.out.println("NIGHTCHECK OK mimic excludes bows from inventory and fallback, crossbow retained");
            client.packets.clear();
            witness.packets.clear();
            lowHealth(p);
            require(client.all(ClientboundSoundPacket.class).stream().map(x -> x.getSound().value()).toList()
                    .equals(List.of(SoundEvents.PLAYER_ATTACK_SWEEP, SoundEvents.PLAYER_DEATH)), "sword sweep before death");
            require(MimicScene.active(p) && client.all(ClientboundPlayerCombatKillPacket.class).size()==1,
                    "one natural threshold crossing");
            var text = client.all(ClientboundPlayerCombatKillPacket.class).getFirst().message().getString();
            require(text.contains("Last Light") && text.indexOf(profile.name()) != text.lastIndexOf(profile.name()),
                    "named inventory sword and self kill");
            var entities = client.all(ClientboundAddEntityPacket.class);
            require(entities.size()==5 && entities.getFirst().getType()==EntityTypes.PLAYER
                    && entities.stream().allMatch(e -> level.getEntity(e.getId()) == null),
                    "only private avatar, inventory, armor and offhand");
            var snapshot = server.getPlayerList().loadPlayerData(new NameAndId(profile)).orElseThrow();
            p.tick();
            p.doTick();
            require(!p.hurtServer(level, p.damageSources().generic(), 100) && p.getHealth()==4, "staged victim protected");
            for (int i=1;i<=59;i++) {
                PlayerEvents.tick();
                if (i == 21) {
                    client.handleClientCommand(new ServerboundClientCommandPacket(
                            ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
                    client.handleSetCarriedItem(new ServerboundSetCarriedItemPacket(3));
                }
                require(client.reason == null && client.player==p && MimicScene.active(p), "no early respawn or kick");
            }
            checkRun(client, 4);
            PlayerEvents.tick();
            require(localizedKick(client.reason) && witness.packets.isEmpty() && p.getHealth()==4
                    && p.getInventory().getSelectedSlot()==0 && p.getInventory().getItem(22)==sword
                    && p.totalExperience==329 && p.getFoodData().getFoodLevel()==12
                    && p.getFoodData().getSaturationLevel()==2, "private tick 60 disconnect");
            EventCatalog.disconnected(p);
            var next = new Capture(level, profile).player;
            next.load(TagValueInput.create(ProblemReporter.DISCARDING, server.registryAccess(), snapshot));
            var before = next.position();
            var food = next.getFoodData();
            require(food.getFoodLevel()==12 && food.getSaturationLevel()==2, "saved hunger unchanged before return");
            require(EventCatalog.returnFromMimic(next) && food.getFoodLevel()==20 && food.getSaturationLevel()==20,
                    "full hunger and saturation on mimic return");
            food.setFoodLevel(15);
            food.setSaturation(3);
            require(!EventCatalog.returnFromMimic(next) && food.getFoodLevel()==15 && food.getSaturationLevel()==3,
                    "ordinary login does not refill hunger or saturation");
            var distance = next.position().distanceTo(before);
            require(distance>9 && distance<11 && Math.abs(next.getYRot())==180
                    && next.getHealth()==4 && next.experienceLevel==p.experienceLevel && next.totalExperience==329
                    && next.experienceProgress==p.experienceProgress
                    && next.getInventory().getItem(22).getHoverName().getString().equals("Last Light")
                    && next.getItemBySlot(EquipmentSlot.HEAD).is(Items.IRON_HELMET)
                    && next.getOffhandItem().is(Items.SHIELD) && next.getEnderChestInventory().getItem(3).getCount()==3,
                    "reloaded gear, XP, health, ender chest and ten-block turn");
            next.setOnGround(true);
            var after = new Rolls();
            PlayerEvents.of(next).random = after;
            ticks(next, 100);
            require(after.attempts == 0, "rejoin stays quiet");
            next.setHealth(7);
            ticks(next, 1);
            next.setHealth(6);
            ticks(next, 60);
            require(after.attempts == 0, "successful kill restores three seconds");
            ticks(next, 1);
            require(after.attempts == 1, "first roll after return on tick 61");
            System.out.println("NIGHTCHECK OK mimic weapon sounds private and successful kill resets timer");
            PlayerEvents.stop(next);
            client.reason = null;
            client.packets.clear();
            GeyserApi.Session.bedrock = p.getUUID();
            require(commands.execute(command, source)==1 && localizedKick(client.reason)
                    && client.all(ClientboundPlayerCombatKillPacket.class).size()==1
                    && client.all(ClientboundTakeItemEntityPacket.class).isEmpty(), "immediate Geyser fallback");
            EventCatalog.disconnected(p);
            // Leave a 13 by 13 island around the origin. Every return on the ring lost its support.
            var floor = new java.util.HashMap<BlockPos,net.minecraft.world.level.block.state.BlockState>();
            try {
                for (var b : BlockPos.betweenClosed(at.offset(-11,-3,-11),at.offset(11,-1,11))) {
                    if (Math.abs(b.getX()-at.getX())<=6 && Math.abs(b.getZ()-at.getZ())<=6) continue;
                    floor.put(b.immutable(),level.getBlockState(b));
                    level.setBlock(b,Blocks.AIR.defaultBlockState(),Block.UPDATE_NONE);
                }
                require(MimicDeath.rejoin(p) && before.equals(p.position()) && !MimicDeath.rejoin(p)
                        && p.getFoodData().getFoodLevel()==20 && p.getFoodData().getSaturationLevel()==20,
                        "lost landing still restores saturation in place");
                System.out.println("NIGHTCHECK OK full saturation once on mimic return with or without landing");

                // The same island has a safe local route but no possible ten-block return.
                GeyserApi.Session.bedrock = null;
                client.packets.clear();
                client.reason = null;
                witness.packets.clear();
                ScanBudget.beginTick();
                require(commands.execute(command, source) == 1 && MimicScene.active(p),
                        "a missing future return must not block a safe local kill: "
                                + EventRuntime.of(p).lastFailure(MIMIC_DEATH));
                for (int i = 0; i < 60; i++) PlayerEvents.tick();
                require(localizedKick(client.reason) && client.all(ClientboundPlayerCombatKillPacket.class).size() == 1
                        && witness.all(ClientboundPlayerCombatKillPacket.class).isEmpty() && p.isAlive()
                        && p.getHealth() == 4 && p.totalExperience == 329 && before.equals(p.position()),
                        "local kill remains private and preserves the live player");
                EventCatalog.disconnected(p);
                require(MimicDeath.rejoin(p) && before.equals(p.position()) && !MimicDeath.rejoin(p),
                        "no safe return on login keeps the player in place exactly once");
                System.out.println("NIGHTCHECK OK mimic kill with no ten-block return site and safe in-place rejoin");
            } finally {
                floor.forEach((pos,state) -> level.setBlock(pos,state,Block.UPDATE_NONE));
            }
            // With the ground restored the ring is viable, but only the local scan is allowed.
            config.set("limits.maxRadius", 4).apply();
            ScanBudget.beginTick();
            GeyserApi.Session.bedrock = p.getUUID();
            client.reason = null;
            require(commands.execute(command, source) == 1 && localizedKick(client.reason),
                    "a four-block scan limit allows the local scene");
            EventCatalog.disconnected(p);
            ScanBudget.beginTick();
            require(MimicDeath.rejoin(p) && before.equals(p.position()) && ScanBudget.total() == 0,
                    "reconnect respects the radius limit without probing distant terrain");
            System.out.println("NIGHTCHECK OK independent local mimic and reconnect scan limits");
            System.out.println("NIGHTCHECK OK mimic death private loot, respawn denied, localized Java and Geyser kicks and disk return");
        } finally {
            GeyserApi.Session.bedrock = null;
            PlayerEvents.stop(p);
            PlayerEvents.stop(witness.player);
            players.remove(p);
            players.remove(witness.player);
            TestSettings.operator(p, false);
            level.setBlock(edge, Blocks.AIR.defaultBlockState(), Block.UPDATE_NONE);
            for (int i=1;i<=3;i++) level.setBlock(edge.below(i), Blocks.STONE.defaultBlockState(), Block.UPDATE_NONE);
        }
    }
}
