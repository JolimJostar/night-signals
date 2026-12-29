package com.mars.serversidehorror;

import java.util.EnumMap;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;

import static com.mars.serversidehorror.EventId.*;

/** Composition root. Handlers never dispatch another event. Parameterized commands use the same runtime. */
public final class EventCatalog {
    /** Only this composition root can pair an event ID with the code that will run. */
    static final class Binding {
        final EventId id;
        final PlayerAction action;

        private Binding(EventId id, PlayerAction action) {
            this.id = id;
            this.action = action;
        }
    }

    private static final EnumMap<EventId, Binding> defaults = new EnumMap<>(EventId.class);
    static {
        for (var id : ALL) defaults.put(id, new Binding(id, handler(id)));
    }

    static Binding action(EventId id) { return defaults.get(id); }

    private static PlayerAction handler(EventId id) {
        return switch (id) {
            case CHEST -> ChestLid::request;
            case TAB_JOIN -> TabJoin::request;
            case VISITOR -> ScriptedVisitor::request;
            case VOID_LOOP, WRONG_DIMENSION, RECONNECT, OTHER_YOU, LAST_MESSAGE -> sequence(id, null);
            case WATCHER, STARER, RANDOM_STARER, COPY -> WatcherSession::request;
            case JUMPSCARE -> Jumpscares::request;
            case BREAK_TORCHES, REPLACE_TORCHES, LEAVES, FIRE, STRUCTURE_MARKERS -> run -> run.fail(EventPolicy.RETIRED);
            case LIGHTNING -> CosmeticLightning::request;
            case STARE -> MobStare::request;
            case MINING -> PhantomMining::request;
            case STEPS -> Footsteps::request;
            case MIMIC -> MimicSteps::request;
            case SIGN, HEAD, SELF_HEAD, RANDOM_HEAD -> Decorations::request;
            case SPLASH -> WaterSplash::request;
            case BEDROCK -> BedrockPlatform::request;
            case DUNGEON -> DungeonEntry::request;
            case LONG_NIGHT -> NightClock::request;
            case STUCK_DOOR -> StuckDoor::request;
            case DOOR_REOPEN -> HauntedDoor::request;
            case PREVIEW -> run -> EventRuntime.of(run.player).escalation.preview(run);
            case BACKROOMS -> Backrooms::request;
            case LEGACY_SOUND -> SoundList::request;
            case DOOR_UNLOAD, OLD_VILLAGES ->
                    run -> run.fail("Only available from a world hook.");
        };
    }

    private static PlayerAction sequence(EventId id, String name) {
        return run -> VisitorChain.request(run, name, id == OTHER_YOU ? Apparitions::glimpse : null);
    }

    static Binding chain(EventId id, String name) {
        if (!id.chain()) throw new IllegalArgumentException(id.key);
        return new Binding(id, sequence(id, name));
    }

    static Binding watch(EventId id, CommandSourceStack source, String name, int radius, WatcherReveal.Kind mode) {
        if (id != WATCHER && id != STARER && id != COPY) throw new IllegalArgumentException(id.key);
        return new Binding(id, run -> WatcherSession.request(run, source, name, radius, mode));
    }

    static Binding testStare(CommandSourceStack source) {
        return new Binding(STARE, run -> EventRuntime.of(run.player).escalation
                .previewGaze(run, source, () -> MobStare.request(run, true)));
    }

    static int gazeWindow(ServerPlayer player) {
        var group = MobStare.KEY.find(player);
        return group == null ? 0 : group.gazeWindow();
    }

    static Binding gazeWatcher(int ticks) {
        return new Binding(WATCHER, run -> WatcherSession.directed(run, WatcherPlacement.behind(ticks)));
    }

    static void updateGaze(EventRun watcher) {
        var group = MobStare.KEY.find(watcher.player);
        var session = WatcherSession.KEY.find(watcher.player);
        if (group != null && session != null) group.aimAt(session.gazePoint(watcher));
    }

    static Binding radial(EventId id, int radius) {
        if (id == FIRE) return action(id);
        return new Binding(id, switch (id) {
            case LEGACY_SOUND -> run -> SoundList.request(run, radius);
            default -> throw new IllegalArgumentException(id.key);
        });
    }

    static Binding check(DecorationCheck test, String name) {
        return new Binding(test.id, run -> {
            var range = run.id.options(Tuning.Decoration.class).radius();
            return Decorations.search(run, name, range.min(), range.max(), test);
        });
    }

    static Binding ranged(EventId id, int min, int max, String name) {
        if (id == BREAK_TORCHES || id == REPLACE_TORCHES || id == LEAVES) return action(id);
        return new Binding(id, switch (id) {
            case SIGN, HEAD -> run -> Decorations.search(run, name, min, max);
            default -> throw new IllegalArgumentException(id.key);
        });
    }

    static Binding scare(int design) { return new Binding(JUMPSCARE, run -> Jumpscares.numbered(run, design)); }
    static Binding join(String name, int seconds) { return join(name, seconds, VisitorChat.Mode.AUTO); }
    static Binding join(String name, int seconds, VisitorChat.Mode mode) {
        return new Binding(TAB_JOIN, run -> TabJoin.named(run, name, seconds, mode));
    }
    static Binding head(String name) { return new Binding(HEAD, run -> Decorations.request(run, name)); }

    static Binding trip(BackroomsLevel level, boolean boiler) {
        return new Binding(BACKROOMS, run -> Backrooms.visit(run, level, boiler));
    }

    static final Binding NEXT_LEVEL = new Binding(BACKROOMS, Backrooms::advance);
    static final Binding NEXT_ROOM = new Binding(BACKROOMS, Backrooms::nextRoom);
    static final Binding NIGHT_REACTION = new Binding(LONG_NIGHT, run -> true);

    static void prepare(ServerPlayer player) {
        // Passive interception must exist before the first use packet. Other parts are lazy.
        if (EventPolicy.blocked(Settings.current(), STUCK_DOOR, EventCause.NATURAL,
                player.level().dimension().identifier().toString(), Long.MAX_VALUE) == null) StuckDoor.KEY.of(player);
    }

    public static void doorTarget(ServerPlayer player, int id, boolean attack) {
        var door = StuckDoor.KEY.find(player);
        if (door != null && door.interact(id, attack)
                && !EventRuntime.of(player).request(STUCK_DOOR, EventCause.NATURAL).accepted()) door.cancel();
    }

    public static boolean blockDoor(ServerPlayer player, BlockPos pos, BlockState state) {
        return StuckDoor.blockDoor(player, pos, state);
    }

    public static void doorChanged(ServerLevel level, BlockPos pos) { HauntedDoor.changed(level, pos); }
    public static void closedDoor(ServerPlayer player, BlockPos pos) {
        if (!EventPolicy.natural(DOOR_REOPEN, player.level()) || !player.level().isLoaded(pos)
                || !(player.level().getBlockState(pos).getBlock() instanceof net.minecraft.world.level.block.DoorBlock)) return;
        var close = new Binding(DOOR_REOPEN, run -> HauntedDoor.remember(run, pos));
        EventRuntime.of(player).request(close, EventCause.NATURAL);
    }

    public static void stepped(ServerPlayer player) {
        var mimic = MimicSteps.KEY.find(player);
        if (mimic != null) mimic.stepped();
    }

    public static boolean touchDecoration(ServerPlayer player, BlockPos pos) {
        return Decorations.touch(player, pos);
    }

    public static boolean dismissDecoration(ServerPlayer player, BlockPos pos) {
        return Decorations.dismiss(player, pos);
    }

    public static void dugAt(ServerPlayer player, BlockPos pos) {
        var mining = PhantomMining.KEY.find(player);
        if (mining != null) mining.dugAt(pos);
    }

    public static void publicMessage(ServerPlayer sender, String line) { Visitors.publicMessage(sender, SharedChat.fingerprint(line)); }

    public static void realJoin(String name) { Visitors.realJoin(name); }

    public static void disconnected(ServerPlayer player) {
        PlayerEvents.stop(player);
        Jumpscares.disconnected(player);
    }

    static void reset() {
        Profiles.reset();
        Jumpscares.reset();
        ManualTravel.reset();
    }
}
