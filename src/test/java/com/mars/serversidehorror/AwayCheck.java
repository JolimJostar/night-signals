package com.mars.serversidehorror;

import com.mojang.authlib.GameProfile;
import java.util.*;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.*;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import static com.mars.serversidehorror.EventId.*;

public final class AwayCheck {
    private static void check(boolean ok, String why) {
        if (!ok) throw new AssertionError("away " + why);
        System.out.println("NIGHTCHECK OK away " + why);
    }

    private static ServerPlayer player(ServerLevel level, String name, List<Packet<?>> packets) {
        var profile = new GameProfile(UUID.randomUUID(), name);
        var server = level.getServer();
        var p = new ServerPlayer(server, level, profile, ClientInformation.createDefault());
        new ServerGamePacketListenerImpl(server, new Connection(PacketFlow.SERVERBOUND), p,
                CommonListenerCookie.createInitial(profile, false)) {
            @Override public void send(Packet<?> packet) { packets.add(packet); }
            @Override public boolean hasClientLoaded() { return true; }
        };
        return p;
    }

    private static void tick(int count) { for (int i = 0; i < count; i++) PlayerEvents.tick(); }

    private static void login(ServerPlayer p, TestSettings settings, EventId id) {
        PlayerEvents.stop(p);
        settings.isolate(id).set("events." + id.key + ".oneIn", 1).set("graceDays", -1).apply();
        PlayerMemory.leave(p);
        PlayerMemory.of(p.level().getServer()).get(p.getUUID()).disconnectedAt -= 3_600_000L;
        PlayerMemory.join(p);
        PlayerEvents.of(p).random = RandomSource.create(321);
        NaturalEvents.join(p, true);
    }

    private static void items(ServerPlayer p) {
        var inv = p.getInventory();
        var random = RandomSource.create(57);
        inv.clearContent();
        var sword = new ItemStack(Items.DIAMOND_SWORD);
        sword.setDamageValue(32);
        var lantern = new ItemStack(Items.LANTERN);
        var shield = new ItemStack(Items.SHIELD);
        inv.setItem(20, sword);
        inv.setItem(13, lantern);
        inv.setItem(Inventory.SLOT_OFFHAND, shield);
        var plan = new AwayInventory(p);
        check(plan.mining(random, false), "existing tool and light");
        plan.apply(p);
        check(p.getMainHandItem() == sword && sword.getDamageValue() == 32 && p.getOffhandItem() == lantern
                && inv.getItem(13) == shield && !inv.contains(new ItemStack(Items.TORCH)), "original items preserved");
        inv.clearContent();
        inv.setItem(Inventory.SLOT_OFFHAND, shield);
        plan = new AwayInventory(p);
        check(plan.mining(random, true), "Bedrock supplies");
        plan.apply(p);
        check(p.getOffhandItem() == shield && inv.contains(new ItemStack(Items.TORCH)), "Bedrock offhand unchanged");
        for (int i = 0; i < 36; i++) inv.setItem(i, new ItemStack(Items.DIRT, 64));
        check(!new AwayInventory(p).mining(random, false) && p.getOffhandItem() == shield
                && inv.getNonEquipmentItems().stream().allMatch(s -> s.is(Items.DIRT) && s.getCount() == 64),
                "no spill or partial change when full");
        inv.clearContent();
    }

    public static void run(CommandSourceStack op, BlockPos at) throws Exception {
        var level = op.getLevel();
        var server = level.getServer();
        var players = server.getPlayerList().getPlayers();
        var own = new ArrayList<Packet<?>>();
        var seen = new ArrayList<Packet<?>>();
        var p = player(level, "AwayViewer", own);
        var witness = player(level, "AwayWitness", seen);
        var absent = player(level, "AwayMiner", new ArrayList<>());
        var store = level.getDataStorage();
        var memory = PlayerMemory.of(server);
        var skins = ProfileStore.of(server);
        var old = new HashMap<BlockPos, BlockState>();
        var chest = at.east(2);
        var distant = at.west(6);
        players.add(p);
        players.add(witness);
        TestSettings.operator(p, true);
        try (var settings = new TestSettings()) {
            store.set(PlayerMemory.TYPE, new PlayerMemory());
            store.set(ProfileStore.TYPE, new ProfileStore(List.of(absent.getGameProfile())));
            for (int y : new int[]{-1, -13, -18})
                for (var pos : BlockPos.betweenClosed(at.offset(-14,y,-14), at.offset(14,y,14))) {
                    old.put(pos.immutable(), level.getBlockState(pos));
                    level.setBlock(pos, Blocks.STONE.defaultBlockState(), Block.UPDATE_NONE);
                }
            for (var pos : List.of(chest, distant)) {
                old.put(pos, level.getBlockState(pos));
                level.setBlock(pos, Blocks.CHEST.defaultBlockState(), Block.UPDATE_NONE);
            }
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            p.snapTo(at, 0, 0);
            witness.snapTo(at.south(), 0, 0);
            absent.snapTo(at.east(), 0, 0);
            PlayerMemory.leave(absent);
            old.put(at.north(3), level.getBlockState(at.north(3)));
            level.setBlock(at.north(3), Blocks.CRAFTING_TABLE.defaultBlockState(), Block.UPDATE_NONE);
            var route = new VisitorRoute();
            ScanBudget.beginTick();
            route.choose(level, at, at, distant, RandomSource.create(1), new ScanBudget());
            check(route.interest != null && !route.steps.isEmpty()
                    && route.steps.getLast().distManhattan(route.interest) == 1, "walk to a station without crossing it");
            level.setBlock(at.north(3), old.get(at.north(3)), Block.UPDATE_NONE);
            var view = ChunkTrackingView.of(p.chunkPosition(), 5);
            p.setChunkTrackingView(view);
            witness.setChunkTrackingView(view);
            settings.isolate(TAB_JOIN).set("privacy.resolveTextures", false).apply();
            own.clear();
            seen.clear();
            var dispatcher = server.getCommands().getDispatcher();
            check(dispatcher.execute("horror join AwayMiner 60 silent", op.withEntity(p)) == 1, "silent TAB arrival");
            tick(12);
            var fake = Visitors.KEY.of(p).visitor("AwayMiner").orElseThrow();
            int id = fake.getId();
            for (var packets : List.of(own, seen))
                check(packets.stream().anyMatch(a -> a instanceof ClientboundAddEntityPacket b && b.getId() == id)
                        && packets.stream().anyMatch(ClientboundTrackedWaypointPacket.class::isInstance)
                        && packets.stream().noneMatch(ClientboundDisguisedChatPacket.class::isInstance), "same body, locator and no chat");
            check(level.getEntity(id) == null && !fake.getUUID().equals(absent.getUUID()), "unregistered identity");
            witness.setChunkTrackingView(ChunkTrackingView.EMPTY);
            tick(1);
            check(seen.stream().anyMatch(ClientboundRemoveEntitiesPacket.class::isInstance), "lost chunk removed body");
            witness.setChunkTrackingView(view);
            tick(1);
            witness.snapTo(fake.position().add(0, 0, 1.5));
            seen.clear();
            witness.connection.handleAttack(new ServerboundAttackPacket(id));
            tick(19);
            check(Visitors.KEY.of(p).visitor("AwayMiner").isPresent() && fake.getHealth() == 20
                    && fake.getLookAngle().z > 0.95, "faces attacker without taking damage");
            tick(22);
            check(Visitors.KEY.of(p).visitor("AwayMiner").isEmpty()
                    && seen.stream().anyMatch(ClientboundRemoveEntitiesPacket.class::isInstance)
                    && seen.stream().anyMatch(ClientboundTrackedWaypointPacket.class::isInstance), "timed departure clears marker");
            level.setBlock(chest, Blocks.AIR.defaultBlockState(), Block.UPDATE_NONE);
            settings.set("events.tab_join.tuning.locatorBar", false).apply();
            witness.snapTo(at.south(), 0, 0);
            seen.clear();
            dispatcher.execute("horror join AwayMiner 60 silent", op.withEntity(p));
            tick(95);
            check(seen.stream().anyMatch(ClientboundMoveEntityPacket.PosRot.class::isInstance)
                    && seen.stream().anyMatch(ClientboundBlockEventPacket.class::isInstance)
                    && seen.stream().noneMatch(ClientboundTrackedWaypointPacket.class::isInstance)
                    && ChestBlockEntity.getOpenCount(level, distant) == 0, "shared lid without actual opener, marker disabled");
            Visitors.realJoin("AwayMiner");
            check(seen.stream().anyMatch(ClientboundRemoveEntitiesPacket.class::isInstance), "real login removes double");
            PlayerEvents.stop(p);
            level.setBlock(chest, Blocks.CHEST.defaultBlockState(), Block.UPDATE_NONE);
            items(p);
            var inv = p.getInventory();
            var a = new ItemStack(Items.APPLE, 4);
            var b = new ItemStack(Items.DIAMOND, 7);
            inv.setItem(0, a);
            inv.setItem(10, b);
            settings.isolate(LOGIN_SHUFFLE).set("graceDays", -1).set("events.login_shuffle.oneIn", 1).apply();
            PlayerMemory.leave(p);
            var record = PlayerMemory.of(server).get(p.getUUID());
            check(!PlayerMemory.consumeAbsence(p, record.disconnectedAt + 3_599_999), "below an hour");
            PlayerMemory.leave(p);
            NaturalEvents.join(p, true);
            check(inv.getItem(0) == a && record.disconnectedAt == 0, "quick reconnect skips guaranteed roll");
            login(p, settings, LOGIN_SHUFFLE);
            check(inv.getItem(0) == b && inv.getItem(10) == a && a.getCount() == 4 && b.getCount() == 7, "swap exactly the existing stacks");
            own.clear();
            seen.clear();
            var loginOrigin = p.position();
            login(p, settings, LOGIN_CHEST);
            tick(10);
            var opening = own.stream().filter(ClientboundBlockEventPacket.class::isInstance)
                    .map(ClientboundBlockEventPacket.class::cast).findFirst().orElseThrow();
            var selected = opening.getPos();
            check((selected.equals(chest) || selected.equals(distant)) && opening.getB1() == 1
                    && p.position().equals(loginOrigin), "private lid is ready before arrival");
            own.clear();
            tick(1);
            check(p.blockPosition().distManhattan(selected) == 1
                    && p.getLookAngle().dot(Vec3.atCenterOf(selected).subtract(p.getEyePosition()).normalize()) > 0.99
                    && own.stream().anyMatch(ClientboundPlayerPositionPacket.class::isInstance)
                    && own.stream().anyMatch(c -> c instanceof ClientboundBlockEventPacket e
                            && e.getPos().equals(selected) && e.getB1() == 0)
                    && seen.stream().noneMatch(ClientboundBlockEventPacket.class::isInstance)
                    && ChestBlockEntity.getOpenCount(level, selected) == 0,
                    "login lands facing the chest and closes its private lid on the arrival tick");
            p.snapTo(loginOrigin);
            login(p, settings, LOGIN_CHEST);
            tick(4);
            settings.set("events.login_chest.enabled", false).apply();
            tick(1);
            check(!EventRuntime.of(p).has(LOGIN_CHEST) && own.getLast() instanceof ClientboundBlockEventPacket last
                    && last.getB1() == 0, "disable restores the current lid");
            var origin = p.position();
            login(p, settings, LOGIN_SHIFT);
            tick(80);
            double dist = origin.distanceTo(p.position());
            check(dist >= 3 && dist <= 8, "short safe shift");
            p.snapTo(origin);
            LightningCheck.settleLight(p);
            inv.clearContent();
            login(p, settings, LOGIN_CAVE);
            tick(101);
            var tool = p.getMainHandItem();
            var torches = p.getOffhandItem();
            int cobble = inv.countItem(Items.COBBLESTONE);
            check(p.position().distanceTo(origin) <= 300 && p.getY() < origin.y && (tool.is(Items.IRON_PICKAXE) || tool.is(Items.IRON_SWORD))
                    && tool.getDamageValue() * 4 >= tool.getMaxDamage() && tool.getDamageValue() * 10 <= tool.getMaxDamage() * 6
                    && torches.is(Items.TORCH) && torches.getCount() >= 10 && torches.getCount() <= 25
                    && cobble >= 32 && cobble <= 54 && inv.countItem(Items.COAL) > 0
                    && inv.countItem(Items.RAW_IRON) + inv.countItem(Items.RAW_COPPER) > 0, "cave landing and full mining kit");

            PlayerEvents.stop(p);
            p.snapTo(at.west(3), 0, 0);
            var start = p.position();
            var source = op.withEntity(p);
            inv.clearContent();
            inv.setItem(0, a);
            inv.setItem(10, b);
            settings.only().isolate(LOGIN_SHUFFLE).apply();
            long stamp = record.disconnectedAt;
            check(dispatcher.execute("horror away", source) == 1 && inv.getItem(0) == b
                    && dispatcher.execute("horror target @s away shuffle", source) == 1 && inv.getItem(0) == a,
                    "random manual selection and targeted shuffle without reconnect");
            settings.set("events.login_shuffle.manual", false).apply();
            check(dispatcher.execute("horror away", source) == 0, "random command honors manual veto");
            settings.isolate(LOGIN_CHEST).apply();
            var chosen = new HashSet<BlockPos>();
            PlayerEvents.of(p).random = RandomSource.create(61);
            for (int i = 0; i < 16; i++) {
                own.clear();
                if (dispatcher.execute("horror away chest", source) != 1) throw new AssertionError("manual chest");
                tick(11);
                var shut = own.stream().filter(c -> c instanceof ClientboundBlockEventPacket e && e.getB1() == 0)
                        .map(ClientboundBlockEventPacket.class::cast).findFirst().orElseThrow();
                chosen.add(shut.getPos());
                if (p.blockPosition().distManhattan(shut.getPos()) != 1
                        || dispatcher.execute("horror back", source) != 1 || !p.position().equals(start))
                    throw new AssertionError("manual chest position and return");
            }
            check(chosen.equals(Set.of(chest, distant)), "manual random choice can select either chest");
            // Only one eligible chest, at the inclusive edge of the search radius.
            var edge = p.blockPosition().west(32);
            var outside = p.blockPosition().east(33);
            for (var pos : List.of(edge, outside)) {
                for (var floor : BlockPos.betweenClosed(pos.offset(-2,-1,-2), pos.offset(2,-1,2))) {
                    old.put(floor.immutable(), level.getBlockState(floor));
                    level.setBlock(floor, Blocks.STONE.defaultBlockState(), Block.UPDATE_NONE);
                }
                old.put(pos, level.getBlockState(pos));
                level.setBlock(pos, Blocks.CHEST.defaultBlockState(), Block.UPDATE_NONE);
            }
            for (var pos : List.of(chest.above(), distant.above(), edge.above())) {
                old.put(pos, level.getBlockState(pos));
                level.setBlock(pos, Blocks.STONE.defaultBlockState(), Block.UPDATE_NONE);
            }
            check(dispatcher.execute("horror away chest", source) == 0 && p.position().equals(start),
                    "blocked chests and 33 blocks rejected");
            level.setBlock(edge.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_NONE);
            var container = (ChestBlockEntity)level.getBlockEntity(edge);
            var contents = new ItemStack(Items.EMERALD, 12);
            container.setItem(0, contents);
            settings.set("capabilities.travel", false).apply();
            check(dispatcher.execute("horror away chest", source) == 0, "chest travel veto");
            settings.set("capabilities.travel", true).apply();
            check(dispatcher.execute("horror target @s away chest", source) == 1, "target chest 32 blocks away");
            tick(11);
            check(p.blockPosition().distManhattan(edge) == 1 && container.getItem(0) == contents
                    && contents.getCount() == 12 && ChestBlockEntity.getOpenCount(level, edge) == 0
                    && dispatcher.execute("horror back", source) == 1 && p.position().equals(start),
                    "32-block arrival preserves real inventory and supports back");
            check(dispatcher.execute("horror away chest", source) == 1, "queue chest to revalidate");
            tick(9);
            var obstruction = edge.north();
            old.put(obstruction, level.getBlockState(obstruction));
            level.setBlock(obstruction, Blocks.GLASS.defaultBlockState(), Block.UPDATE_NONE);
            tick(3);
            check(p.position().equals(start) && level.getBlockState(obstruction).is(Blocks.GLASS)
                    && !EventRuntime.of(p).has(LOGIN_CHEST) && dispatcher.execute("horror back", source) == 0,
                    "late obstruction cancels arrival without removing a block or saving a return");
            settings.isolate(LOGIN_SHIFT).apply();
            check(dispatcher.execute("horror away shift", source) == 1, "manual shift");
            tick(100);
            check(start.distanceTo(p.position()) >= 3 && start.distanceTo(p.position()) <= 8
                    && dispatcher.execute("horror back", source) == 1 && p.position().equals(start), "manual shift return");
            settings.isolate(LOGIN_CAVE).apply();
            PlayerEvents.of(p).random = RandomSource.create(321);
            check(dispatcher.execute("horror target @s away cave", source) == 1, "manual cave");
            tick(101);
            check(p.getY() < start.y && inv.countItem(Items.COBBLESTONE) >= 32
                    && dispatcher.execute("horror back", source) == 1 && p.position().equals(start)
                    && record.disconnectedAt == stamp && p.connection.hasClientLoaded(),
                    "manual cave grants kit, returns and preserves real connection history");
        } finally {
            PlayerEvents.stop(p);
            PlayerEvents.stop(witness);
            players.remove(p);
            players.remove(witness);
            TestSettings.operator(p, false);
            old.forEach((pos, state) -> level.setBlock(pos, state, Block.UPDATE_NONE));
            store.set(PlayerMemory.TYPE, memory);
            store.set(ProfileStore.TYPE, skins);
        }
    }
}
