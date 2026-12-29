package com.mars.serversidehorror;

import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Unit;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SkullBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.entity.SkullBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import static com.mars.serversidehorror.EventId.*;

/** One client-only illusion per source and viewer. No world writes, even during cleanup. */
final class Decorations extends TerrainJob {
    private static final Map<EventId,SessionKey<Decorations>> KEYS = Map.of(
            SIGN, new SessionKey<>(Decorations::new), HEAD, new SessionKey<>(Decorations::new),
            RANDOM_HEAD, new SessionKey<>(Decorations::new), SELF_HEAD, new SessionKey<>(Decorations::new));
    private static final double FOCUS = Math.cos(Math.toRadians(15));
    private final ServerPlayer player;
    private final ServerLevel level;
    private BlockPos chosen, corner, shown;
    private SignContext context;
    private String text;
    private int min, max, seen, corners, rotation, focus;
    private boolean exposed, refresh;
    private ClientboundBlockEntityDataPacket data;

    private Decorations(ServerPlayer player) {
        this.player = player;
        level = player.level();
    }

    static boolean request(EventRun run) { return request(run, null); }

    static boolean request(EventRun run, String name) {
        var options = run.id.options(Tuning.Decoration.class);
        if (run.cause != EventCause.MANUAL) {
            var range = options.radius();
            return search(run, name, range.min(), range.max());
        }
        String content = content(run, name);
        if (content == null) return run.fail("No usable decoration content.");
        var job = KEYS.get(run.id).of(run.player);
        if (job.run != null) return run.fail("Decoration already active.");
        var player = run.player;
        var center = player.blockPosition().relative(player.getDirection(), options.manualDistance());
        for (var at : BlockPos.withinBoxByManhattanDistance(center, 3, 2, 3)) {
            if (at.distSqr(player.blockPosition()) < 4 || !job.free(at)) continue;
            int facing = run.id == SIGN ? DecorationSites.sign(player, at)
                    : (DecorationSites.facing(at, player.position()) + 8) % 16;
            if (facing < 0 || !DecorationSites.loaded(player, at)) continue;
            job.begin(run, null);
            job.text = content;
            job.max = options.manualDistance() + 5;
            job.show(at.immutable(), facing);
            return run.success(Text.pick("Visible only to you at ", "Только для вас в точке ") + at.toShortString());
        }
        return run.fail("No clear floor nearby.");
    }

    static boolean search(EventRun run, String name, int min, int max) {
        if (!ScanBudget.radius(min, max)) return run.fail("Invalid decoration radius.");
        var job = KEYS.get(run.id).of(run.player);
        if (job.run != null) return run.fail("Decoration already active.");
        var context = run.id == SIGN && name == null
                ? SignContext.choose(run, run.id.options(Tuning.Decoration.class), min, max) : null;
        String content = context == null ? content(run, name)
                : context.lines().get(run.random.nextInt(context.lines().size()));
        if (content == null) return run.fail("No usable decoration content.");
        job.text = content;
        job.context = context;
        job.min = min;
        job.max = max;
        var center = context == null ? run.player.blockPosition() : context.anchor();
        int radius = context == null ? max : context.radius();
        job.begin(run, new BlockSearch(job.level, center.below(), radius, Math.min(radius, 3), s -> !s.isAir()));
        run.queue();
        return run.success("Searching for a concealed floor.");
    }

    static String signText(List<String> entries, String line) {
        // Some old Windows configs decoded the UTF-8 apostrophe as Windows-1251.
        // Distinguish that exact stock pool from custom lists, which stay literal.
        if (ConfigLists.SIGNS.equals(entries)) return Text.tr(line);
        if (entries.size() == ConfigLists.SIGNS.size() && ConfigLists.SIGNS.equals(entries.stream()
                .map(s -> s.replace("вЂ™", "’")).toList())) return Text.tr(line.replace("вЂ™", "’"));
        return line;
    }

    private static String content(EventRun run, String requested) {
        if (run.id == SELF_HEAD) requested = run.player.getScoreboardName();
        if (requested == null) {
            List<String> entries = run.id == RANDOM_HEAD ? Profiles.getSeenPlayers(run.player.level().getServer())
                    : run.id.options(Tuning.Decoration.class).entries();
            if (entries.isEmpty()) return null;
            requested = entries.get(run.random.nextInt(entries.size()));
            if (run.id == SIGN) return signText(entries, requested);
        }
        if (run.id == SIGN) return requested;
        return requested.length() <= 16 && requested.matches("[.]?[A-Za-z0-9_]+") ? requested : null;
    }

    private static Decorations at(ServerPlayer player, BlockPos pos) {
        for (var key : KEYS.values()) {
            var part = key.find(player);
            if (part != null && pos.equals(part.shown)) return part;
        }
        return null;
    }

    private boolean free(BlockPos pos) {
        return DecorationSites.supported(level, pos) && at(player, pos) == null;
    }

    private enum Site { SIGN_BOARD, BEHIND, CORNER }

    private Site site(BlockPos pos) {
        double distance = pos.distSqr(player.blockPosition());
        if (distance < Math.max(4, min * min) || distance > max * max || !free(pos)
                || !DecorationSites.loaded(player, pos)) return null;
        if (run.id == SIGN) {
            if (context != null && !context.accepts(player, pos)) return null;
            int face = DecorationSites.sign(player, pos);
            return face >= 0 && (DecorationSites.outsideView(player, pos, true)
                    || !DecorationSites.exposed(run, pos, true, face)) ? Site.SIGN_BOARD : null;
        }
        if (!DecorationSites.head(level, pos)) return null;
        if (DecorationSites.behind(player, pos))
            return DecorationSites.outsideView(player, pos, false) && DecorationSites.exposed(run, pos, false, 0)
                    ? Site.BEHIND : null;
        if (DecorationSites.corner(player, pos) && !DecorationSites.exposed(run, pos, false, 0))
            return Site.CORNER;
        return null;
    }

    private boolean consider(BlockPos support, BlockState state) {
        var pos = support.above();
        var kind = site(pos);
        if (kind == Site.CORNER) {
            if (run.random.nextInt(++corners) == 0) corner = pos.immutable();
        } else if (kind != null && run.random.nextInt(++seen) == 0) chosen = pos.immutable();
        return true;
    }

    @Override void advance() {
        if (shown != null) {
            watch();
            return;
        }
        if (!search.advance(run.scans, DecorationSites.MAX_RAYS, this::consider)) return;
        if (!run.scans.canTrace(DecorationSites.MAX_RAYS)) return;
        var pos = corner != null && (chosen == null || run.random.nextBoolean()) ? corner : chosen;
        // Revalidate position, camera, cover and landmark after the last budget slice.
        var kind = pos == null || context != null && !context.valid(player) ? null : site(pos);
        if (kind == null) {
            run.cancel("No concealed floor available.");
            return;
        }
        exposed = kind == Site.BEHIND;
        show(pos, kind == Site.SIGN_BOARD ? DecorationSites.sign(player, pos)
                : (DecorationSites.facing(pos, player.position()) + 4 + run.random.nextInt(9)) % 16);
    }

    private void show(BlockPos pos, int facing) {
        search = null;
        shown = pos;
        rotation = facing;
        // Use detached entities for vanilla serialization only. Sign.setText would broadcast a world update.
        BlockEntity entity;
        ItemStack stack;
        if (run.id == SIGN) {
            entity = new SignBlockEntity(pos, Blocks.OAK_SIGN.defaultBlockState());
            stack = new ItemStack(Items.OAK_SIGN);
            var lines = text.split("\\R", 5);
            var board = SignText.EMPTY.asMutable();
            for (int i = 0; i < 4; i++) board.setLine(i, Component.literal(i < lines.length ? lines[i] : ""));
            var value = board.asImmutable();
            stack.set(DataComponents.SIGN_TEXT_FRONT, value);
            stack.set(DataComponents.SIGN_TEXT_BACK, value);
            stack.set(DataComponents.WAXED, Unit.INSTANCE);
        } else {
            entity = new SkullBlockEntity(pos, Blocks.PLAYER_HEAD.defaultBlockState());
            stack = new ItemStack(Items.PLAYER_HEAD);
            var profile = Profiles.fakeProfile(level.getServer(), text);
            stack.set(DataComponents.PROFILE, profile.properties().isEmpty() && Settings.current().privacy.resolveTextures()
                    ? ResolvableProfile.createUnresolved(text) : ResolvableProfile.createResolved(profile));
        }
        entity.applyComponentsFromItemStack(stack);
        entity.setLevel(level);
        data = ClientboundBlockEntityDataPacket.create(entity);
        send();
        run.start();
    }

    private void send() {
        var state = run.id == SIGN ? Blocks.OAK_SIGN.defaultBlockState().setValue(StandingSignBlock.ROTATION, rotation)
                : Blocks.PLAYER_HEAD.defaultBlockState().setValue(SkullBlock.ROTATION, rotation);
        player.connection.send(new ClientboundBlockUpdatePacket(shown, state));
        player.connection.send(data);
    }

    private void watch() {
        int range = Math.max(32, max + 8);
        if (shown.distSqr(player.blockPosition()) > range * range || !DecorationSites.supported(level, shown)
                || !DecorationSites.loaded(player, shown)) {
            run.complete();
            return;
        }
        if (refresh) {
            refresh = false;
            send();
        }
        boolean sign = run.id == SIGN;
        if (sign && run.discovered()) return;
        if (!run.scans.canTrace(DecorationSites.MAX_RAYS)) return;
        if (!DecorationSites.exposed(run, shown, sign, rotation)) {
            focus = 0;
            if (!sign && exposed) run.complete();
            return;
        }
        exposed = true;
        var offset = DecorationSites.target(shown, sign).subtract(player.getEyePosition());
        double dot = player.getLookAngle().dot(offset.normalize());
        if (!run.discovered()) {
            focus = dot >= FOCUS && offset.lengthSqr() <= 16 * 16 ? focus + 1 : 0;
            if (focus >= 6) run.discover();
        } else if (!sign && DecorationSites.outsideView(player, shown, false)) {
            int facing = DecorationSites.facing(shown, player.position());
            if (rotation != facing) {
                rotation = facing;
                send();
            }
        }
    }

    static boolean touch(ServerPlayer player, BlockPos pos) {
        var job = at(player, pos);
        if (job == null) return false;
        // Vanilla corrects the predicted interaction with real air after the use handler returns.
        job.refresh = true;
        return true;
    }

    static boolean dismiss(ServerPlayer player, BlockPos pos) {
        var job = at(player, pos);
        if (job == null || !player.isWithinBlockInteractionRange(pos, 1.0)) return false;
        // A real block may have arrived between the last tick and this interaction.
        job.run.complete();
        job.clear();
        return true;
    }

    @Override void clear() {
        if (shown != null && player.level() == level && player.connection != null
                && !player.hasDisconnected() && level.isLoaded(shown)) {
            player.connection.send(new ClientboundBlockUpdatePacket(level, shown));
            var actual = level.getBlockEntity(shown);
            var update = actual == null ? null : actual.getUpdatePacket();
            if (update != null) player.connection.send(update);
        }
        shown = chosen = corner = null;
        exposed = refresh = false;
        seen = corners = focus = 0;
        text = null;
        context = null;
        data = null;
        super.clear();
    }
}
