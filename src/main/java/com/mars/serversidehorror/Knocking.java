package com.mars.serversidehorror;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoorBlock;

/** A single private encounter. Investigation commits a response even if the source disappears. */
final class Knocking extends SessionPart {
    static final SessionKey<Knocking> KEY = new SessionKey<>(Knocking::new);
    enum Source { ANY, DOOR, WINDOW }
    private enum Reply {
        CHEST(25), DOOR(25), STEPS(25), MINING(20), TAP(5);
        final int weight;
        Reply(int weight) { this.weight = weight; }
    }
    private static final int[][] RHYTHMS = {{0, 7, 15}, {0, 5, 24}, {0, 9, 15, 19},
            {0, 6, 13, 76, 83}, {0, 4, 9, 18}};
    private final ServerPlayer player;
    private final ServerLevel level;
    private EventRun run;
    private Tuning.Knock options;
    private KnockSites.Source origin, second;
    private KnockSites.Furniture furniture;
    private List<BlockPos> path;
    private BlockPos below, fallback;
    private Reply reply, last;
    private int[] rhythm;
    private int age, gaze, hit, delay, end;

    private Knocking(ServerPlayer player) {
        this.player = player;
        level = player.level();
    }

    static boolean request(EventRun run, Source mode) {
        return KEY.of(run.player).begin(run, mode);
    }

    private boolean begin(EventRun request, Source mode) {
        if (run != null || player.isSpectator() || player.isSleeping()) return false;
        options = request.id.options(Tuning.Knock.class);
        origin = new KnockSites(player).find(request, mode, options.distance());
        if (origin == null) return request.fail(Text.pick(
                "No suitable closed wooden door or window in range. Check the requested material and standing space.",
                "Нет подходящей закрытой деревянной двери или окна. Проверьте материал и свободное место рядом."));
        run = request;
        age = gaze = delay = 0;
        int roll = run.random.nextInt(100);
        rhythm = RHYTHMS[roll < 40 ? 0 : roll < 65 ? 1 : roll < 80 ? 2 : roll < 90 || origin.door() ? 3 : 4];
        hit = 1;
        tap(origin);
        return run.start();
    }

    private void sound(BlockPos at, SoundEvent sound, float pitch) {
        PrivateSound.sound(player, at, sound, SoundSource.BLOCKS, options.volume(), pitch);
    }

    private void tap(KnockSites.Source site) {
        sound(site.pos(), site.door() ? SoundEvents.WOOD_HIT : SoundEvents.GLASS_HIT,
                (site.door() ? .72f : 1.02f) + run.random.nextFloat() * .14f);
    }

    // Called for the actual user's click on either half, including opening and closing in one tick.
    void usedDoor(BlockPos pos) {
        if (run != null && !run.discovered() && origin.door() && origin.matches(pos) && run.valid()) investigate();
    }

    private void investigate() {
        run.discover();
        delay = options.response().roll(run.random::nextInt);
    }

    @Override void tick() {
        if (run == null) return;
        if (!run.valid()) { clear(true); return; }
        if (reply != null) { advance(); return; }
        if (run.discovered()) {
            if (--delay == 0) respond();
            return;
        }
        age++;
        if (origin.near(player)) {
            investigate();
            return;
        }
        if (!origin.intact(level)) { finish(); return; }
        gaze = origin.investigating(player) ? gaze + 1 : 0;
        if (gaze >= 15) { investigate(); return; }
        if (age >= options.investigationTicks()) { finish(); return; }
        if (hit < rhythm.length && age == rhythm[hit]) {
            tap(origin);
            hit++;
        }
    }

    private void respond() {
        var sites = new KnockSites(player);
        sites.alternatives(run, origin);
        below = sites.mining();
        var possible = new ArrayList<Reply>();
        if (sites.chest != null) possible.add(Reply.CHEST);
        if (sites.otherDoor != null) possible.add(Reply.DOOR);
        possible.add(Reply.STEPS);
        if (below != null) possible.add(Reply.MINING);
        if (sites.second != null) possible.add(Reply.TAP);
        if (possible.size() > 1) possible.remove(last);
        int ticket = run.random.nextInt(possible.stream().mapToInt(r -> r.weight).sum());
        for (var choice : possible) {
            if ((ticket -= choice.weight) < 0) { reply = choice; break; }
        }
        last = reply;
        age = 0;
        switch (reply) {
            case CHEST -> {
                furniture = sites.chest;
                PrivateBlocks.lid(player, furniture.pos(), 1);
                if (furniture.partner() != null) PrivateBlocks.lid(player, furniture.partner(), 1);
                sound(furniture.pos(), ((ChestBlock)Blocks.CHEST).getOpenChestSound(), 1);
                end = 60 + run.random.nextInt(81);
            }
            case DOOR -> {
                furniture = sites.otherDoor;
                PrivateBlocks.door(player, furniture.pos(), furniture.state().cycle(DoorBlock.OPEN), options.volume());
                end = 60 + run.random.nextInt(41);
            }
            case MINING -> {
                sound(below, level.getBlockState(below).getSoundType().getHitSound(), .9f);
                end = 32;
            }
            case TAP -> {
                second = sites.second;
                tap(second);
                end = 7;
            }
            case STEPS -> {
                int strides = 3 + run.random.nextInt(5);
                path = sites.walk(strides);
                fallback = player.blockPosition().relative(player.getDirection().getOpposite(), 2);
                step(0);
                end = (strides - 1) * 7;
            }
        }
    }

    private void step(int index) {
        if (!path.isEmpty()) {
            var floor = path.get(Math.min(index, path.size() - 1));
            if (level.isLoaded(floor) && !level.getBlockState(floor).isAir()) {
                StepAudio.play(player, floor, floor.getX() + .5, floor.getY() + 1, floor.getZ() + .5,
                        options.volume() * 1.5f, .95f + run.random.nextFloat() * .1f);
                return;
            }
        }
        // A missing floor, a spent search budget or moving over a drop must never swallow the reply.
        sound(fallback, SoundEvents.WOOD_STEP, .91f + run.random.nextFloat() * .13f);
    }

    private void advance() {
        age++;
        switch (reply) {
            case CHEST, DOOR -> {
                if (!furniture.valid(level) || reply == Reply.DOOR
                        && furniture.pos().distToCenterSqr(player.position()) < 2.25) {
                    finish();
                    return;
                }
                if (reply == Reply.CHEST && age == end)
                    sound(furniture.pos(), ((ChestBlock)Blocks.CHEST).getCloseChestSound(), 1);
            }
            case MINING -> {
                if (!level.isLoaded(below) || !level.getBlockState(below).isSolidRender()) { finish(); return; }
                if (age % 4 == 0) {
                    var type = level.getBlockState(below).getSoundType();
                    sound(below, age % 16 == 0 ? type.getBreakSound() : type.getHitSound(), .88f + run.random.nextFloat() * .14f);
                }
            }
            case TAP -> { if (age == end && second.intact(level)) tap(second); }
            case STEPS -> { if (age % 7 == 0) step(age / 7); }
        }
        if (age >= end) finish();
    }

    private void finish() {
        run.complete();
        clear(true);
    }

    @Override void stop(boolean connected) { clear(connected); }

    private void clear(boolean connected) {
        if (connected && player.level() == level && furniture != null) {
            if (reply == Reply.DOOR) PrivateBlocks.restoreDoor(player, furniture.pos());
            else {
                PrivateBlocks.restoreLid(player, furniture.pos());
                if (furniture.partner() != null) PrivateBlocks.restoreLid(player, furniture.partner());
            }
        }
        run = null;
        origin = second = null;
        furniture = null;
        path = null;
        reply = null;
    }
}
