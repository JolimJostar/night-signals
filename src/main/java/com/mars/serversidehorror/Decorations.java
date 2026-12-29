package com.mars.serversidehorror;

import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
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
    private DoorAccess.Nearest lookup, verification;
    private DecorationCheck check;
    private boolean turned;
    private String headName;
    private List<String> messages;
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
        var job = KEYS.get(run.id).of(run.player);
        if (job.run != null) return run.fail("Decoration already active.");
        if (!job.prepare(run, name, null)) return run.fail("No usable decoration content.");
        var player = run.player;
        var center = player.blockPosition().relative(player.getDirection(), options.manualDistance());
        for (var at : BlockPos.withinBoxByManhattanDistance(center, 3, 2, 3)) {
            if (at.distSqr(player.blockPosition()) < 4 || !job.free(at)) continue;
            int facing = run.id == SIGN ? DecorationSites.sign(player, at)
                    : (DecorationSites.facing(at, player.position()) + 8) % 16;
            if (facing < 0 || !DecorationSites.loaded(player, at)) continue;
            job.begin(run, null);
            job.max = options.manualDistance() + 5;
            job.show(at.immutable(), facing);
            return run.success(Text.pick("Visible only to you at ", "Только для вас в точке ") + at.toShortString());
        }
        return run.fail("No clear floor nearby.");
    }

    static boolean search(EventRun run, String name, int min, int max) {
        return search(run, name, min, max, null);
    }

    static boolean search(EventRun run, String name, int min, int max, DecorationCheck test) {
        if (!ScanBudget.radius(min, max)) return run.fail("Invalid decoration radius.");
        var job = KEYS.get(run.id).of(run.player);
        if (job.run != null) return run.fail("Decoration already active.");
        job.check = test;
        job.min = min;
        job.max = max;
        boolean contextual = run.id == SIGN && name == null && test != DecorationCheck.GENERAL;
        if (contextual) job.lookup = SignContext.searchDoor(run, min, max, test == null ? null : test.location);
        if (job.lookup != null && !job.lookup.advance(run.scans)) {
            // A dense build can span several sections. Continue within the same job and timeout.
            job.search = job.lookup.blocks;
        } else if (!job.prepareSearch(run, name, contextual)) {
            job.clear();
            return false;
        }
        job.begin(run, job.search);
        run.queue();
        return run.success(test == null ? "Searching for a concealed floor."
                : Text.pick("Searching for a hidden site · ", "Поиск скрытого места · ") + DecorationCheck.range(run.id));
    }

    private boolean prepareSearch(EventRun run, String name, boolean contextual) {
        var requested = check == null ? null : check.location;
        var door = lookup == null ? null : lookup.result(player);
        lookup = null;
        context = contextual ? SignContext.choose(run, min, max, requested, door) : null;
        if (requested != null && context == null) return run.fail(check.unavailable());
        if (!prepare(run, name, context)) return run.fail("No usable decoration content.");
        var center = context == null ? player.blockPosition() : context.anchor();
        int radius = context == null ? max : context.radius();
        search = new BlockSearch(level, center.below(), radius, Math.min(radius, 3), s -> !s.isAir());
        return true;
    }

    private boolean prepare(EventRun run, String requested, SignContext location) {
        if (run.id == SIGN) {
            messages = location == null ? run.id.options(Tuning.Decoration.class).entries() : location.lines();
            return !messages.isEmpty();
        }
        if (run.id == SELF_HEAD) requested = run.player.getScoreboardName();
        if (requested == null) {
            List<String> entries = run.id == RANDOM_HEAD ? Profiles.getSeenPlayers(run.player.level().getServer())
                    : run.id.options(Tuning.Decoration.class).entries();
            if (entries.isEmpty()) return false;
            requested = entries.get(run.random.nextInt(entries.size()));
        }
        if (requested.length() > 16 || !requested.matches("[.]?[A-Za-z0-9_]+")) return false;
        headName = requested;
        return true;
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
            if (context != null && !context.fits(player, pos)) return null;
            int face = DecorationSites.sign(player, pos);
            return face >= 0 && (DecorationSites.outsideView(player, pos, true)
                    || !DecorationSites.exposed(run, pos, true, face)) ? Site.SIGN_BOARD : null;
        }
        if (!DecorationSites.head(level, pos)) return null;
        if (check != DecorationCheck.CORNER && DecorationSites.behind(player, pos))
            return DecorationSites.outsideView(player, pos, false) && DecorationSites.exposed(run, pos, false, 0)
                    ? Site.BEHIND : null;
        if (check != DecorationCheck.BEHIND && DecorationSites.corner(player, pos)
                && !DecorationSites.exposed(run, pos, false, 0))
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
        if (lookup != null) {
            if (!lookup.advance(run.scans)) return;
            if (!prepareSearch(run, null, true)) {
                run.cancel(run.message());
                return;
            }
        }
        if (!search.advance(run.scans, DecorationSites.MAX_RAYS, this::consider)) return;
        if (chosen != null && context != null && context.entrance() != null) {
            if (verification == null) verification = new DoorAccess.Nearest(level, context.entrance().bed());
            if (!verification.advance(run.scans)) return;
            if (!context.entrance().equals(verification.result(player))) chosen = null;
        }
        if (!run.scans.canTrace(DecorationSites.MAX_RAYS)) return;
        var pos = corner != null && (chosen == null || run.random.nextBoolean()) ? corner : chosen;
        // Revalidate position, camera, cover and landmark after the last budget slice.
        var kind = pos == null || context != null && !context.valid(run, pos) ? null : site(pos);
        if (kind == null) {
            run.cancel(check == null ? "No concealed floor available." : check.failed());
            return;
        }
        exposed = kind == Site.BEHIND;
        show(pos, kind == Site.SIGN_BOARD ? DecorationSites.sign(player, pos)
                : (DecorationSites.facing(pos, player.position()) + 4 + run.random.nextInt(9)) % 16);
        if (check != null) check.placed(player, pos, context, kind == Site.CORNER);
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
            boolean stock = SignMessages.stock(messages);
            var lines = SignMessages.pick(run, messages).split("\\R", 5);
            var board = SignText.EMPTY.asMutable();
            for (int i = 0; i < 4; i++) board.setLine(i, SignMessages.row(i < lines.length ? lines[i] : "", stock));
            var value = board.asImmutable();
            stack.set(DataComponents.SIGN_TEXT_FRONT, value);
            stack.set(DataComponents.SIGN_TEXT_BACK, value);
            stack.set(DataComponents.WAXED, Unit.INSTANCE);
        } else {
            entity = new SkullBlockEntity(pos, Blocks.PLAYER_HEAD.defaultBlockState());
            stack = new ItemStack(Items.PLAYER_HEAD);
            var profile = Profiles.fakeProfile(level.getServer(), headName);
            stack.set(DataComponents.PROFILE, profile.properties().isEmpty() && Settings.current().privacy.resolveTextures()
                    ? ResolvableProfile.createUnresolved(headName) : ResolvableProfile.createResolved(profile));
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
            if (check != null) check.tell(player, Text.pick("Removed · out of range or site changed.",
                    "Видение исчезло · вы отошли или место изменилось."));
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
            if (!sign && exposed) {
                if (check != null) check.tell(player, Text.pick("Head vanished behind cover.", "Голова исчезла за преградой."));
                run.complete();
            }
            return;
        }
        exposed = true;
        var offset = DecorationSites.target(shown, sign).subtract(player.getEyePosition());
        double dot = player.getLookAngle().dot(offset.normalize());
        if (!run.discovered()) {
            focus = dot >= FOCUS && offset.lengthSqr() <= 16 * 16 ? focus + 1 : 0;
            if (focus >= 6) {
                run.discover();
                if (check != null) check.tell(player, sign
                        ? Text.pick("Sign discovered. Break it or leave the area.", "Табличка замечена. Сломайте её или отойдите.")
                        : Text.pick("Head discovered. Look away.", "Голова замечена. Отвернитесь."));
            }
        } else if (!sign && DecorationSites.outsideView(player, shown, false)) {
            int facing = DecorationSites.facing(shown, player.position());
            if (rotation != facing) {
                rotation = facing;
                send();
                if (check != null && !turned) {
                    turned = true;
                    check.tell(player, Text.pick("Head turned toward you. Move behind cover.",
                            "Голова повернулась к вам. Зайдите за преграду."));
                }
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
        if (job.check != null) job.check.tell(player, Text.pick("Dismissed without drops.", "Видение исчезло без дропа."));
        job.run.complete();
        job.clear();
        return true;
    }

    static String status(ServerPlayer player, EventId id) {
        var job = KEYS.get(id).find(player);
        if (job == null || job.run == null) return "";
        if (job.shown == null) return Text.pick(" · searching", " · поиск");
        String state = job.turned ? Text.pick("turned", "повернулась")
                : job.run.discovered() ? Text.pick("discovered", "замечено") : Text.pick("unseen", "не замечено");
        return " · " + state + " · " + job.shown.toShortString();
    }

    static int stopChecks(ServerPlayer player) {
        int stopped = DecorationCheck.stopReport(player);
        for (var key : KEYS.values()) {
            var job = key.find(player);
            if (job == null || job.check == null) continue;
            job.check = null;
            job.run.cancel("Session ended.");
            job.clear();
            stopped++;
        }
        return stopped;
    }

    @Override void clear() {
        if (check != null && run != null && (run.phase() == EventOutcome.Phase.CANCELLED || run.phase() == EventOutcome.Phase.EXPIRED)
                && player.connection != null && !player.hasDisconnected()) check.tell(player, Text.tr(run.message()));
        check = null;
        turned = false;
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
        headName = null;
        messages = null;
        context = null;
        lookup = verification = null;
        data = null;
        super.clear();
    }
}
