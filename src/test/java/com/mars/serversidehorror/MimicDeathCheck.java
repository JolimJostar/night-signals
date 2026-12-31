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
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.NameAndId;
import net.minecraft.util.ProblemReporter;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueInput;
import org.geysermc.geyser.api.GeyserApi;

import static com.mars.serversidehorror.EventId.MIMIC_DEATH;
import static com.mars.serversidehorror.SettingsCheck.require;

public final class MimicDeathCheck {
    private static final class Capture extends ServerGamePacketListenerImpl {
        final List<Packet<?>> packets = new ArrayList<>();
        Component reason;
        Capture(ServerLevel level, GameProfile profile) {
            super(level.getServer(), new Connection(PacketFlow.SERVERBOUND),
                    new ServerPlayer(level.getServer(), level, profile, ClientInformation.createDefault()),
                    CommonListenerCookie.createInitial(profile, false));
        }
        @Override public void send(Packet<?> packet) { packets.add(packet); }
        @Override public void disconnect(Component message) { reason = message; }
        <T> List<T> all(Class<T> type) {
            return packets.stream().filter(type::isInstance).map(type::cast).toList();
        }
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
            var command = "horror mimicdeath";
            config.only("mimic_death").isolate(MIMIC_DEATH).apply();
            require(commands.execute(command, source) == 0, "healthy rejected");
            p.setHealth(4);
            config.set("events.mimic_death.enabled", false).apply();
            require(commands.execute(command, source) == 0, "mimic disabled");
            config.set("events.mimic_death.enabled", true).apply();
            level.setBlock(edge, Blocks.LAVA.defaultBlockState(), Block.UPDATE_NONE);
            require(commands.execute(command, source) == 0, "nearby lava");
            level.setBlock(edge, Blocks.AIR.defaultBlockState(), Block.UPDATE_NONE);
            for (int i=1;i<=3;i++) level.setBlock(edge.below(i), Blocks.AIR.defaultBlockState(), Block.UPDATE_NONE);
            require(commands.execute(command, source) == 0, "void column");
            for (int i=1;i<=3;i++) level.setBlock(edge.below(i), Blocks.STONE.defaultBlockState(), Block.UPDATE_NONE);
            require(commands.execute(command, source) == 1 && MimicDeath.active(p), "forced mimic " + EventRuntime.of(p).lastFailure(MIMIC_DEATH) + " at " + p.position() + " ground " + p.onGround());
            require(commands.execute("horror stop", source) == 1 && !MimicDeath.active(p)
                    && !MimicDeath.rejoin(p) && client.all(ClientboundContainerClosePacket.class).size()==1
                    && client.all(ClientboundPlayerInfoRemovePacket.class).size()==1, "stop dismisses death and cancels return");
            var sword = new ItemStack(Items.DIAMOND_SWORD);
            sword.set(DataComponents.CUSTOM_NAME, Component.literal("Last Light"));
            p.getInventory().setItem(22, sword);
            p.getInventory().setItem(0, new ItemStack(Items.GOLD_INGOT, 11));
            p.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
            p.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
            p.getEnderChestInventory().setItem(3, new ItemStack(Items.DIAMOND, 3));
            p.giveExperiencePoints(329);
            p.getFoodData().setFoodLevel(12);
            var rng = RandomSource.create(976);
            PlayerEvents.of(p).random = rng;
            for (int i=0;i<60;i++) {
                var weapon = MimicDeath.weapon(List.of(new ItemStack(Items.NETHERITE_AXE)), rng);
                require(!weapon.is(Items.NETHERITE_AXE) && !weapon.is(Items.NETHERITE_SWORD)
                        && (weapon.is(Items.BOW) || weapon.is(net.minecraft.tags.ItemTags.SWORDS)
                        || weapon.is(net.minecraft.tags.ItemTags.AXES)), "fallback weapon");
            }
            client.packets.clear();
            witness.packets.clear();
            NaturalEvents.tick(p);
            require(!MimicDeath.active(p), "no low-health login loop");
            p.setHealth(6);
            NaturalEvents.tick(p);
            p.setHealth(4);
            p.setOnGround(false);
            NaturalEvents.tick(p);
            require(!MimicDeath.active(p), "wait for knockback to end");
            p.setOnGround(true);
            NaturalEvents.tick(p);
            require(MimicDeath.active(p) && client.all(ClientboundPlayerCombatKillPacket.class).size()==1,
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
                require(client.reason == null && client.player==p && MimicDeath.active(p), "no early respawn or kick");
            }
            var pickups = client.all(ClientboundTakeItemEntityPacket.class);
            require(pickups.size()==4 && pickups.stream().allMatch(t -> t.getPlayerId()==entities.getFirst().getId())
                    && pickups.stream().mapToInt(ClientboundTakeItemEntityPacket::getAmount).sum()==14
                    && pickups.stream().map(ClientboundTakeItemEntityPacket::getItemId).distinct().count()==4,
                    "all fake stacks collected once");
            PlayerEvents.tick();
            require(client.reason != null && client.reason.getString().contains("username") && witness.packets.isEmpty() && p.getHealth()==4
                    && p.getInventory().getSelectedSlot()==0 && p.getInventory().getItem(22)==sword
                    && p.totalExperience==329 && p.getFoodData().getFoodLevel()==12, "private tick 60 disconnect");
            EventCatalog.disconnected(p);
            var next = new Capture(level, profile).player;
            next.load(TagValueInput.create(ProblemReporter.DISCARDING, server.registryAccess(), snapshot));
            var before = next.position();
            require(EventCatalog.returnFromMimic(next) && !EventCatalog.returnFromMimic(next), "single return");
            var distance = next.position().distanceTo(before);
            require(distance>9 && distance<11 && Math.abs(next.getYRot())==180
                    && next.getHealth()==4 && next.experienceLevel==p.experienceLevel && next.totalExperience==329
                    && next.experienceProgress==p.experienceProgress && next.getFoodData().getFoodLevel()==12
                    && next.getInventory().getItem(22).getHoverName().getString().equals("Last Light")
                    && next.getItemBySlot(EquipmentSlot.HEAD).is(Items.IRON_HELMET)
                    && next.getOffhandItem().is(Items.SHIELD) && next.getEnderChestInventory().getItem(3).getCount()==3,
                    "reloaded gear, XP, health, food, ender chest and ten-block turn");
            NaturalEvents.tick(next);
            require(!MimicDeath.active(next), "rejoin stays quiet");
            PlayerEvents.stop(next);
            client.reason = null;
            client.packets.clear();
            GeyserApi.Session.bedrock = p.getUUID();
            require(commands.execute(command, source)==1 && client.reason != null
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
                require(MimicDeath.rejoin(p) && before.equals(p.position()) && !MimicDeath.rejoin(p),
                        "lost landing leaves vanilla location unchanged");
            } finally {
                floor.forEach((pos,state) -> level.setBlock(pos,state,Block.UPDATE_NONE));
            }
            System.out.println("NIGHTCHECK OK mimic death private loot, respawn denied, tick 60 kick and disk return");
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
