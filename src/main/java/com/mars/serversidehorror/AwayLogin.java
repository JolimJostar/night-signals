package com.mars.serversidehorror;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import static com.mars.serversidehorror.EventId.*;

/** A single opportunity at login. Never chase a player who has started playing. */
final class AwayLogin extends TerrainJob {
    private static final SessionKey<AwayLogin> KEY = new SessionKey<>(AwayLogin::new);
    private final ServerPlayer player;
    private final ServerLevel level;
    private Vec3 origin;
    private static final int CHEST_RADIUS = 32;
    private static final int LID_TICKS = 10;
    private record Arrival(ChestView lid, BlockPos feet) {}
    private Arrival arrival;
    private int ticks, openedAt;

    private AwayLogin(ServerPlayer player) {
        this.player = player;
        level = player.level();
    }

    private static boolean ready(ServerPlayer p, boolean manual) {
        return TravelSafety.ready(p) && (p.gameMode() == GameType.SURVIVAL || manual && p.isCreative())
                && p.containerMenu == p.inventoryMenu
                && p.inventoryMenu.getCarried().isEmpty() && p.level() == p.level().getServer().overworld();
    }

    static boolean request(EventRun run) {
        var p = run.player;
        if (!ready(p, run.manual())) return run.fail("Stand in the Overworld in Survival or Creative with no menu open.");
        var job = KEY.of(p);
        if (job.run != null) return run.fail("Another encounter is active.");
        if (run.id == LOGIN_SHUFFLE) {
            var plan = new AwayInventory(p);
            if (!plan.shuffle(run.random)) return run.fail("No items to shuffle.");
            plan.apply(p);
            return true;
        }
        job.origin = p.position();
        if (run.manual() && run.id == LOGIN_CHEST) {
            job.arrival = job.chooseChest(run);
            if (job.arrival == null) return run.fail("No safe chest within 32 blocks.");
        }
        if (!run.manual() && Settings.current().privacy.rememberLocations()) {
            var profile = PlayerMemory.of(p.level().getServer()).get(p.getUUID());
            if (profile != null && profile.logout().isPresent()) {
                var last = profile.logout().get();
                if (last.dimension() != p.level().dimension() || last.position().distanceToSqr(p.position()) > 4)
                    return false;
                job.origin = last.position();
            }
        }
        job.ticks = 0;
        job.begin(run, null);
        return run.queue();
    }

    @Override void advance() {
        if (!ready(player, run.manual()) || player.position().distanceToSqr(origin) > 4 || player.hurtTime > 0) {
            run.cancel("Login interrupted.");
            return;
        }
        // Allow the ordinary login chunk stream to arrive. Never request a chunk for the search.
        if (++ticks > 100) { run.expire("No safe return site."); return; }
        if (!level.isLoaded(player.blockPosition())) return;
        if (run.id == LOGIN_CHEST) {
            chest();
            return;
        }
        if (ticks < 3) return;
        boolean cave = run.id == LOGIN_CAVE;
        BlockPos site = cave ? caveSite() : nearby();
        if (site == null) return;
        AwayInventory plan = null;
        if (cave) {
            plan = new AwayInventory(player);
            if (!plan.mining(run.random, GeyserPlayers.isBedrock(player.getUUID()) || player.getScoreboardName().startsWith("."))) {
                run.cancel("No room for supplies.");
                return;
            }
        }
        if (!safe(level, site)) return;
        ManualTravel.land(run, site.getX() + 0.5, site.getY(), site.getZ() + 0.5);
        if (plan != null) plan.apply(player);
        run.complete();
    }

    private boolean tracked(BlockPos pos) {
        return level.isLoaded(pos) && level.getChunkSource().chunkMap
                .isChunkTracked(player, pos.getX() >> 4, pos.getZ() >> 4);
    }

    private boolean tracked(ChestView chest) {
        return tracked(chest.pos()) && (chest.other() == null || tracked(chest.other()));
    }

    // Draw without replacement. Count a double chest once even when it straddles two chunks.
    private Arrival chooseChest(EventRun request) {
        var center = BlockPos.containing(origin);
        var candidates = new ArrayList<ChestView>();
        var seen = new HashSet<BlockPos>();
        for (int x = (center.getX() - CHEST_RADIUS) >> 4; x <= (center.getX() + CHEST_RADIUS) >> 4; x++)
            for (int z = (center.getZ() - CHEST_RADIUS) >> 4; z <= (center.getZ() + CHEST_RADIUS) >> 4; z++) {
                var chunk = level.getChunkSource().getChunkNow(x, z);
                if (chunk == null) continue;
                for (var pos : chunk.getBlockEntities().keySet()) {
                    if (!request.scans.take()) return null;
                    if (pos.distSqr(center) > CHEST_RADIUS * CHEST_RADIUS || seen.contains(pos)) continue;
                    var chest = ChestView.find(level, pos);
                    if (chest == null || !tracked(chest)) continue;
                    if (chest.other() != null) seen.add(chest.other());
                    candidates.add(chest);
                }
            }
        while (!candidates.isEmpty()) {
            int index = request.random.nextInt(candidates.size());
            var chest = candidates.get(index);
            candidates.set(index, candidates.getLast());
            candidates.removeLast();
            var halves = chest.other() == null ? List.of(chest.pos()) : List.of(chest.pos(), chest.other());
            var front = level.getBlockState(chest.pos()).getValue(ChestBlock.FACING);
            for (var dir : List.of(front, front.getClockWise(), front.getCounterClockWise(), front.getOpposite())) {
                for (var half : halves) {
                    var beside = half.relative(dir);
                    // A shelf can put the chest one block above the player's feet.
                    for (var feet : List.of(beside, beside.below())) {
                        if (request.scans.reserve(40) != 40) return null;
                        if (tracked(feet) && safe(level, feet)) return new Arrival(chest, feet);
                    }
                }
            }
        }
        return null;
    }

    private void chest() {
        if (arrival == null) {
            // On login, wait for the local chunk stream before choosing a destination.
            if (!tracked(player.blockPosition())) return;
            arrival = chooseChest(run);
            if (arrival == null) {
                if (player.connection.hasClientLoaded()) run.cancel("No safe chest within 32 blocks.");
                return;
            }
        }
        var lid = arrival.lid();
        var feet = arrival.feet();
        if (!tracked(lid) || !tracked(feet) || !lid.equals(ChestView.find(level, lid.pos()))) {
            run.cancel("No safe chest within 32 blocks.");
            return;
        }
        if (openedAt == 0) {
            if (!safe(level, feet)) { run.cancel("No safe return site."); return; }
            // Vanilla animates at 0.1 per tick. Prime the private lid before the arrival packet.
            lid.show(player, true, false);
            openedAt = ticks;
            run.start();
            return;
        }
        if (ticks - openedAt < LID_TICKS || !player.connection.hasClientLoaded()) return;
        if (!safe(level, feet)) { run.cancel("No safe return site."); return; }
        var landing = Vec3.atBottomCenterOf(feet);
        var center = Vec3.atCenterOf(lid.pos());
        if (lid.other() != null) center = center.lerp(Vec3.atCenterOf(lid.other()), 0.5);
        var look = center.subtract(landing.add(0, player.getEyeHeight(), 0));
        float yaw = (float)Math.toDegrees(Math.atan2(-look.x, look.z));
        float pitch = (float)-Math.toDegrees(Math.atan2(look.y, look.horizontalDistance()));
        ManualTravel.land(run, landing.x, landing.y, landing.z, yaw, pitch);
        lid.show(player, false, true);
        openedAt = 0;
        run.complete();
    }

    private static boolean safe(ServerLevel level, BlockPos pos) {
        if (!SafeFooting.clear(level, pos) || TravelSafety.occupied(level, pos, pos.above())) return false;
        int exits = 0;
        for (var dir : Direction.Plane.HORIZONTAL) {
            var side = pos.relative(dir);
            if (!level.isLoaded(side)) return false;
            for (int dy = -1; dy <= 1; dy++) {
                var block = level.getBlockState(side.above(dy));
                if (!block.getFluidState().isEmpty() || block.is(BlockTags.FIRE) || block.is(Blocks.MAGMA_BLOCK)
                        || block.is(Blocks.CACTUS) || block.is(Blocks.POWDER_SNOW)
                        || block.is(BlockTags.CAMPFIRES) || block.is(Blocks.SWEET_BERRY_BUSH)) return false;
            }
            if (SafeFooting.clear(level, side)) exits++;
        }
        return exits >= 2 && level.getEntitiesOfClass(Monster.class, new AABB(pos).inflate(8)).isEmpty();
    }

    private BlockPos nearby() {
        var start = BlockPos.containing(origin);
        for (int i = 0; i < 24 && run.scans.reserve(48) == 48; i++) {
            var pos = start.offset(run.random.nextInt(-8, 9), run.random.nextInt(-2, 3), run.random.nextInt(-8, 9));
            double distance = Vec3.atBottomCenterOf(pos).distanceToSqr(origin);
            if (distance >= 9 && distance <= 64 && safe(level, pos)) return pos;
        }
        return null;
    }

    // Random columns in the loaded portion of the 300-block disk. Require a stone floor,
    // an underground roof and a walkable cavity. Surface overhangs and sealed pockets fail.
    private BlockPos caveSite() {
        var start = BlockPos.containing(origin);
        int local = Math.min(300, Math.max(16, level.getServer().getPlayerList().getViewDistance() * 16));
        for (int i = 0; i < 96 && run.scans.take(); i++) {
            // Include distant columns loaded by other players, even with a short view distance.
            int radius = i % 2 == 0 ? local : 300;
            int x = start.getX() + run.random.nextInt(-radius, radius + 1);
            int z = start.getZ() + run.random.nextInt(-radius, radius + 1);
            var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (chunk == null) continue;
            int top = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) - 8;
            int min = level.getMinY() + 3;
            if (top < min) continue;
            int count = top - min + 1, first = run.random.nextInt(count);
            for (int j = 0; j < count && run.scans.take(); j++) {
                var pos = new BlockPos(x, min + (first + j) % count, z);
                if (!chunk.getBlockState(pos).isAir() || !chunk.getBlockState(pos.below()).is(BlockTags.BASE_STONE_OVERWORLD)
                        || Vec3.atBottomCenterOf(pos).distanceToSqr(origin) > 300 * 300) continue;
                if (run.scans.reserve(80) != 80) return null;
                if (Vec3.atBottomCenterOf(pos).distanceToSqr(origin) >= 25 && cavern(level, pos)) return pos;
            }
        }
        return null;
    }

    static boolean cavern(ServerLevel level, BlockPos pos) {
        if (!SafeFooting.clear(level, pos) || !level.getBlockState(pos.below()).is(BlockTags.BASE_STONE_OVERWORLD)
                || !level.isEmptyBlock(pos.above(2)) || level.canSeeSky(pos)) return false;
        for (int y = 3; y <= 32; y++) {
            var roof = level.getBlockState(pos.above(y));
            if (!roof.isAir()) return roof.is(BlockTags.BASE_STONE_OVERWORLD) && safe(level, pos);
        }
        return false;
    }

    @Override void clear() {
        if (openedAt != 0 && player.level() == level && !player.hasDisconnected())
            arrival.lid().show(player, false, false);
        openedAt = 0;
        arrival = null;
        super.clear();
    }
}
