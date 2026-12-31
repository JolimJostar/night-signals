package com.mars.serversidehorror;

import java.util.EnumMap;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.SignText;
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
            case LOGIN_CAVE, LOGIN_SHIFT, LOGIN_SHUFFLE, LOGIN_CHEST -> AwayLogin::request;
            case BED_SIGN -> BedSign::request;
            case CHEST -> ChestLid::request;
            case TAB_JOIN -> TabJoin::request;
            case VISITOR -> ScriptedVisitor::request;
            case VOID_LOOP, WRONG_DIMENSION, OTHER_YOU, LAST_MESSAGE -> sequence(id, null);
            case OVERSTAY -> run -> {
                if (BackroomsLevel.current(run.player.level()) != BackroomsLevel.LOBBY)
                    return run.fail("Dimension excluded.");
                var gen=(BackroomsGenerator)run.player.level().getChunkSource().getGenerator();
                return Overstay.request(run,gen::lamps);
            };
            case PASSING, WATCHER, STARER, RANDOM_STARER, COPY -> WatcherSession::request;
            case JUMPSCARE -> Jumpscares::request;
            case LIGHTNING -> CosmeticLightning::request;
            case STARE -> MobStare::request;
            case MINING -> PhantomMining::request;
            case STEPS -> Footsteps::request;
            case SPRINT -> SprintSteps::request;
            case STAGED_ATTACK -> StagedAttack::request;
            case ARCHER -> run -> Archer.request(run, Apparitions::lookout);
            case MIMIC_DEATH -> MimicDeath::request;
            case MIMIC -> MimicSteps::request;
            case KNOCKING -> run -> Knocking.request(run, Knocking.Source.ANY);
            case SPLASH -> WaterSplash::request;
            case BEDROCK -> BedrockPlatform::request;
            case DUNGEON -> DungeonEntry::request;
            case LONG_NIGHT -> NightClock::request;
            case STUCK_DOOR -> StuckDoor::request;
            case DOOR_REOPEN -> HauntedDoor::request;
            case BACKROOMS -> Backrooms::request;
            case DOOR_UNLOAD -> run -> run.fail("Only available from a world hook.");
        };
    }

    static Binding knock(Knocking.Source source) {
        return new Binding(KNOCKING, run -> Knocking.request(run, source));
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
        return new Binding(id, run -> WatcherSession.request(run, source,
                id == COPY ? run.player.getScoreboardName() : name, radius, mode));
    }

    static Binding testStare(CommandSourceStack source) {
        return new Binding(STARE, run -> EventRuntime.of(run.player).pacing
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

    static Binding scare(int design) {
        return new Binding(JUMPSCARE, run -> Jumpscares.numbered(run, design));
    }
    static Binding join(String name, int seconds) { return join(name, seconds, VisitorChat.Mode.AUTO); }
    static Binding join(String name, int seconds, VisitorChat.Mode mode) {
        return new Binding(TAB_JOIN, run -> TabJoin.named(run, name, seconds, mode));
    }

    static Binding trip(BackroomsLevel level, boolean boiler) {
        return new Binding(BACKROOMS, run -> Backrooms.visit(run, level, boiler));
    }

    static final Binding NEXT_LEVEL = new Binding(BACKROOMS, Backrooms::advance);
    static final Binding NEXT_ROOM = new Binding(BACKROOMS, Backrooms::nextRoom);
    static final Binding NIGHT_REACTION = new Binding(LONG_NIGHT, run -> true);

    public static boolean mimicScene(ServerPlayer player) { return MimicScene.active(player); }

    public static boolean returnFromMimic(ServerPlayer player) { return MimicDeath.rejoin(player); }

    public static void suffocating(ServerPlayer player) {
        if (EventPolicy.blocked(player, BACKROOMS, EventCause.NATURAL) == null)
            BackroomsSurvival.hit(player);
    }

    public static boolean backroomsTick(ServerPlayer player) {
        var level = player.level();
        if (!BackroomsSurvival.tickPlayer(player)) return player.level() != level;
        return EventRuntime.of(player).request(BACKROOMS, EventCause.NATURAL).started();
    }

    static MazeClock clock(ServerPlayer player) {
        if (!(player.level() instanceof BackroomsVisit.MazeLevel maze)) return null;
        return maze.trip.clocks.computeIfAbsent(player.getUUID(), unused -> new MazeClock(PlayerEvents.random(player)));
    }

    static boolean blackout(ServerPlayer player) {
        var room = Overstay.KEY.find(player);
        return room != null && room.blackout();
    }

    // The room effect reports only timing. The normal dispatcher owns all mask requests.
    static boolean overstay(EventRuntime runtime) {
        if (BackroomsLevel.current(runtime.level) != BackroomsLevel.LOBBY
                || runtime.player.isSpectator() || runtime.policy(OVERSTAY, EventCause.NATURAL) != null) return false;
        var room = Overstay.KEY.of(runtime.player);
        if (room.advance() && !runtime.has(OVERSTAY)) runtime.request(OVERSTAY, EventCause.NATURAL);
        if (room.flashDue() && !runtime.has(JUMPSCARE))
            runtime.request(scare(0), EventCause.NATURAL);
        return room.escalated();
    }

    static void prepare(ServerPlayer player) {
        // Passive interception must exist before the first use packet. Other parts are lazy.
        if (EventPolicy.eligible(player) && EventPolicy.blocked(Settings.current(), STUCK_DOOR, EventCause.NATURAL,
                player.level().dimension().identifier().toString(), Long.MAX_VALUE) == null) StuckDoor.KEY.of(player);
    }

    public static void doorTarget(ServerPlayer player, int id, boolean attack) {
        var door = StuckDoor.KEY.find(player);
        if (door != null && door.interact(id, attack)
                && !EventRuntime.of(player).request(STUCK_DOOR, EventCause.NATURAL).accepted()) door.cancel();
    }

    public static boolean blockDoor(ServerPlayer player, BlockPos pos, BlockState state) {
        var knock = Knocking.KEY.find(player);
        if (knock != null) knock.usedDoor(pos);
        return StuckDoor.blockDoor(player, pos, state,
                () -> EventRuntime.of(player).request(STUCK_DOOR, EventCause.NATURAL).started());
    }

    public static void doorChanged(ServerLevel level, BlockPos pos) { HauntedDoor.changed(level, pos); }
    public static void closedDoor(ServerPlayer player, BlockPos pos) {
        if (!EventPolicy.eligible(player) || !EventPolicy.natural(DOOR_REOPEN, player.level()) || !player.level().isLoaded(pos)
                || !(player.level().getBlockState(pos).getBlock() instanceof net.minecraft.world.level.block.DoorBlock)) return;
        var close = new Binding(DOOR_REOPEN, run -> HauntedDoor.remember(run, pos));
        EventRuntime.of(player).request(close, EventCause.NATURAL);
    }

    public static void stepped(ServerPlayer player) {
        var mimic = MimicSteps.KEY.find(player);
        if (mimic != null) mimic.stepped();
    }

    public static void dugAt(ServerPlayer player, BlockPos pos) {
        var mining = PhantomMining.KEY.find(player);
        if (mining != null) mining.dugAt(pos);
    }

    public static void signEdited(ServerPlayer author, SignText before, SignText after, boolean sameLevel) {
        var settings = Settings.current();
        if (!settings.enabled || !settings.privacy.recordSigns()) return;
        var message = SignMessage.changed(before, after);
        if (message == null) return;
        SignHistory.record(author, message);
        if (sameLevel) BackroomsArchive.record(author, message);
    }

    public static void publicMessage(ServerPlayer sender, String line) { Visitors.publicMessage(sender, SharedChat.fingerprint(line)); }

    public static boolean visitorHit(ServerPlayer player, int id) { return Visitors.attack(player, id); }
    public static void realJoin(String name) { Visitors.realJoin(name); }

    public static void disconnected(ServerPlayer player) {
        SavedDataHorror.disconnected(player);
        PlayerEvents.stop(player);
        Jumpscares.disconnected(player);
    }

    static void reset() {
        Profiles.reset();
        Jumpscares.reset();
        ManualTravel.reset();
    }
}
