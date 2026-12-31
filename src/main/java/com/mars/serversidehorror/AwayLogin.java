package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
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
    private ChestView lid;
    private int ticks, remaining;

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
        if (run.manual() && run.id == LOGIN_CHEST && nearestChest(p.level(), p.position(), run.scans) == null)
            return run.fail("No nearby chest.");
        job.origin = p.position();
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
        if (lid != null) {
            if (!lid.equals(ChestView.find(level, lid.pos()))) run.cancel("Chest in use.");
            else if (--remaining <= 0) {
                lid.show(player, false, true);
                lid = null;
                run.complete();
            }
            return;
        }
        if (!ready(player, run.manual()) || player.position().distanceToSqr(origin) > 4 || player.hurtTime > 0) {
            run.cancel("Login interrupted.");
            return;
        }
        // Allow the ordinary login chunk stream to arrive. Never request a chunk for the search.
        if (++ticks > 100) { run.expire("No safe return site."); return; }
        if (ticks < 3 || !level.isLoaded(player.blockPosition())) return;
        if (run.id == LOGIN_CHEST) {
            if (!player.connection.hasClientLoaded()) return;
            var nearest = nearestChest(level, player.position(), run.scans);
            if (nearest == null) { run.cancel("No nearby chest."); return; }
            if (!level.getChunkSource().chunkMap.isChunkTracked(player, nearest.pos().getX() >> 4, nearest.pos().getZ() >> 4)) return;
            lid = nearest;
            lid.show(player, true, false);
            remaining = 14;
            run.start();
            return;
        }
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

    // Use the loaded block entity index, including both halves of a double chest.
    static ChestView nearestChest(ServerLevel level, Vec3 center, ScanBudget budget) {
        var at = BlockPos.containing(center);
        double best = 16 * 16;
        ChestView result = null;
        for (int x = (at.getX() >> 4) - 1; x <= (at.getX() >> 4) + 1; x++)
            for (int z = (at.getZ() >> 4) - 1; z <= (at.getZ() >> 4) + 1; z++) {
                var chunk = level.getChunkSource().getChunkNow(x, z);
                if (chunk == null) continue;
                for (var pos : chunk.getBlockEntities().keySet()) {
                    if (!budget.take()) return null;
                    double distance = Vec3.atCenterOf(pos).distanceToSqr(center);
                    if (distance > best) continue;
                    var candidate = ChestView.find(level, pos);
                    if (candidate != null) { best = distance; result = candidate; }
                }
            }
        return result;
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
        if (lid != null && player.level() == level && !player.hasDisconnected()) lid.show(player, false, false);
        lid = null;
        super.clear();
    }
}
