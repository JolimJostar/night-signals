package com.mars.serversidehorror;

import com.google.gson.Gson;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.util.RandomSource;
import java.util.stream.Collectors;

/** One private, world-anchored flash per viewer. */
public final class Jumpscares extends SessionPart {
    record Cell(double x, double y, int c, double r, double z) {}
    private record Design(int id, List<Cell> points) {}
    enum Mode { RANDOM, PERIPHERAL, DISTANT }
    private static final Design[] DESIGNS = load();
    // Command IDs are also used by saved cycles. They outlive changes to the array order.
    private static final List<Integer> DEFAULTS = Arrays.stream(DESIGNS).map(Design::id).toList();
    private static final Map<String,Integer> NUMBERS = DEFAULTS.stream()
            .collect(Collectors.toUnmodifiableMap(String::valueOf, id -> id));
    private static final Map<UUID, Rotation> pools = new HashMap<>();
    static final SessionKey<Jumpscares> KEY = new SessionKey<>(Jumpscares::new);
    private final ServerPlayer viewer;
    private EventRun pending, showing;
    private int[] displayIds;
    private int remaining;
    private Vec3 anchor, direction;
    private int stable, retry, design, elapsed;

    private Jumpscares(ServerPlayer viewer) { this.viewer = viewer; }

    private static Tuning.Scare options() { return EventId.JUMPSCARE.options(Tuning.Scare.class); }


    private static Design[] load() {
        try (var input = Jumpscares.class.getResourceAsStream("/night-signals-masks.json");
             var reader = new InputStreamReader(Objects.requireNonNull(input), StandardCharsets.UTF_8)) {
            return new Gson().fromJson(reader, Design[].class);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot load Night Signals masks", e);
        }
    }

    public static int count() { return DEFAULTS.size(); }
    static List<Integer> ids() { return DEFAULTS; }

    public static final class Rotation {
        private final List<Integer> allowed;
        private final RandomSource random;
        private List<Integer> choices;
        private final Set<Integer> seen = new LinkedHashSet<>();
        private final Set<Integer> customSeen = new LinkedHashSet<>();
        private int previous;

        public Rotation() { this(SavedDataHorror.ScareCycle.EMPTY); }

        public Rotation(SavedDataHorror.ScareCycle saved) { this(saved, RandomSource.create()); }

        private Rotation(SavedDataHorror.ScareCycle saved, RandomSource random) {
            this.random = random;
            choices = allowed = options().designs();
            previous = allowed.contains(saved.previous()) ? saved.previous() : 0;
            seen.addAll(saved.seen());
            seen.retainAll(allowed);
            if (seen.size() == allowed.size()) seen.clear();
        }

        public SavedDataHorror.ScareCycle snapshot() {
            return new SavedDataHorror.ScareCycle(List.copyOf(seen), previous);
        }

        public int next() { return shown(draw()); }

        private int draw() {
            List<Integer> unseen = new ArrayList<>(choices);
            unseen.removeAll(choices.equals(allowed) ? seen : customSeen);
            if (unseen.isEmpty()) return 0;
            // At a cycle boundary every design is unseen, but avoid an immediate repeat.
            if (unseen.size() > 1) unseen.remove(Integer.valueOf(previous));
            return unseen.get(random.nextInt(unseen.size()));
        }

        // A numbered command also counts, including the very first scare of a cycle.
        public int shown(int id) {
            if (!allowed.contains(id)) return 0;
            if (seen.add(id) && seen.size() == allowed.size()) seen.clear();
            if (!choices.equals(allowed) && choices.contains(id) && customSeen.add(id)
                    && customSeen.size() == choices.size()) customSeen.clear();
            previous = id;
            return id;
        }

        public boolean set(String input) {
            var ids = new LinkedHashSet<Integer>();
            if (input.trim().equalsIgnoreCase("default") || input.trim().equalsIgnoreCase("all")) ids.addAll(allowed);
            else for (String token : input.trim().split("[,\\s]+")) {
                Integer id = NUMBERS.get(token);
                if (id == null || !allowed.contains(id)) return false;
                ids.add(id);
            }
            if (ids.isEmpty()) return false;
            if (ids.size() == choices.size() && ids.containsAll(choices)) return true;
            choices = ids.size() == allowed.size() && ids.containsAll(allowed) ? allowed : List.copyOf(ids);
            customSeen.clear();
            return true;
        }
    }

    private static SavedDataHorror history(ServerPlayer player) {
        return player.level().getServer().overworld().getDataStorage().computeIfAbsent(SavedDataHorror.TYPE);
    }

    private static Rotation rotation(ServerPlayer player) {
        var pool = pools.get(player.getUUID());
        if (pool == null || !pool.allowed.equals(options().designs())) {
            pool = new Rotation(history(player).cycle(player.getUUID()), PlayerEvents.random(player));
            pools.put(player.getUUID(), pool);
        }
        return pool;
    }

    static int setPool(ServerPlayer player, String input) {
        var blocked = EventPolicy.blocked(player, EventId.JUMPSCARE, EventCause.MANUAL);
        if (blocked != null || !options().customPool()) {
            player.sendSystemMessage(Text.component(blocked != null ? blocked : "Custom pools disabled."));
            return 0;
        }
        var pool = rotation(player);
        if (!pool.set(input)) {
            player.sendSystemMessage(Component.literal(Text.pick("Choose from " + pool.allowed + ", default, or all.", "Выберите " + pool.allowed + ", default или all.")));
            return 0;
        }
        KEY.of(player).design = 0;
        player.sendSystemMessage(Component.literal(Text.pick("Your jumpscares for this session: ", "Ваши скримеры на этот сеанс: ") + pool.choices));
        return 1;
    }

    private static void playCue(ServerPlayer player) {
        var config = options();
        if (!config.audible()) return;
        // A single sample seed keeps both layers in phase. Each layer is at most one.
        var pos = Vec3.atCenterOf(player.getOnPos());
        long seed = PlayerEvents.random(player).nextLong();
        var cue = SoundEvents.AMBIENT_CAVE;
        var first = new ClientboundSoundPacket(cue, SoundSource.AMBIENT, pos.x, pos.y, pos.z,
                Math.min(1f, config.volume()), config.pitch(), seed);
        if (config.volume() <= 1) player.connection.send(first);
        else player.connection.send(new ClientboundBundlePacket(List.of(first,
                new ClientboundSoundPacket(cue, SoundSource.AMBIENT, pos.x, pos.y, pos.z,
                        config.volume() - 1, config.pitch(), seed))));
    }

    static boolean request(EventRun run) {
        if (run.cause == EventCause.MANUAL) return numbered(run, 0, Mode.RANDOM);
        if (!options().available()) return run.fail("No jumpscare output enabled.");
        var part = KEY.of(run.player);
        if (part.pending != null) return run.fail("Jumpscare already pending.");
        part.pending = run;
        part.elapsed = part.design = part.stable = part.retry = 0;
        part.anchor = run.player.getEyePosition();
        part.direction = run.player.getLookAngle().normalize();
        return run.queue();
    }

    static boolean numbered(EventRun run, int number, Mode mode) {
        var allowed = options().designs();
        if (!options().available() || number != 0 && !allowed.contains(number)) return run.fail("Design or effect disabled.");
        if (run.player.isRemoved() || run.player.connection == null) return false;
        var part = KEY.of(run.player);
        if (!options().particles()) {
            playCue(run.player);
            return true; // Audio-only cues do not spend a design.
        }
        int selected = number == 0 ? rotation(run.player).draw() : number;
        var flash = placement(run, selected, mode);
        if (flash == null) return run.fail("No steady clear view.");
        part.show(run, selected, flash);
        return true;
    }

    private static final Map<Integer, ScareMask> MASKS = Arrays.stream(DESIGNS)
            .collect(Collectors.toUnmodifiableMap(Design::id, d -> new ScareMask(d.points)));

    private static ScareMask.Flash placement(EventRun run, int number, Mode requested) {
        var mask = MASKS.get(number);
        boolean edge = requested == Mode.RANDOM ? run.random.nextBoolean() : requested == Mode.PERIPHERAL;
        int side = run.random.nextBoolean() ? 1 : -1;
        boolean bedrock = GeyserPlayers.isBedrock(run.player.getUUID());
        var flash = mask.place(run.player, edge, side, bedrock);
        if (flash == null && requested == Mode.RANDOM) flash = mask.place(run.player, !edge, side, bedrock);
        return flash;
    }

    private void show(EventRun run, int number, ScareMask.Flash flash) {
        if (showing != null) {
            showing.cancel("Replaced by a new reveal.");
            clear(true);
        }
        displayIds = flash.send(viewer);
        // A command can arrive just before tick head. Count only full intervals after that boundary.
        remaining = flash.ticks() + (run.cause == EventCause.MANUAL ? 1 : 0);
        design = 0;
        var pool = rotation(viewer);
        pool.shown(number);
        if (options().cueWithMask()) playCue(viewer);
        showing = run;
        run.start();
        history(viewer).saveCycle(viewer.getUUID(), pool.snapshot());
    }

    private void clear(boolean connected) {
        if (displayIds != null && connected) viewer.connection.send(new ClientboundRemoveEntitiesPacket(displayIds));
        showing = null;
        displayIds = null;
    }

    @Override void stop(boolean connected) {
        clear(connected);
        pending = null;
    }

    @Override void tick() {
        if (showing != null && (!showing.valid() || --remaining == 0)) {
            var done = showing;
            clear(viewer.connection != null && !viewer.hasDisconnected());
            if (done.live()) done.complete();
        }
        if (pending == null) return;
        if (!pending.valid() || ++elapsed > options().timeoutTicks()) {
            pending.expire("No steady clear view.");
            pending = null;
            return;
        }
        var eye = viewer.getEyePosition();
        var look = viewer.getLookAngle().normalize();
        double limit = options().maxMovement();
        if (anchor == null || eye.distanceToSqr(anchor) > limit * limit
                || direction.dot(look) + 1e-12 < options().minLookAlignment()) {
            anchor = eye;
            direction = look;
            stable = retry = 0;
            return;
        }
        if (++stable < options().stableTicks() || retry-- > 0 || showing != null) return;
        retry = options().retryTicks() - 1;
        if (!options().particles()) {
            var ready = pending;
            pending = null;
            if (options().audible()) {
                playCue(viewer);
                ready.complete();
            } else ready.cancel("No jumpscare output enabled.");
            return;
        }
        if (design == 0) design = rotation(viewer).draw();
        var candidate = placement(pending, design, Mode.RANDOM);
        if (candidate == null) {
            // Keep the steady-look test, but leave retries to the personal queue.
            if (pending.fromGrace) {
                pending.expire("No steady clear view.");
                pending = null;
            }
            return; // A blocked view never spends a rotation entry.
        }
        var ready = pending;
        pending = null;
        show(ready, design, candidate);
    }

    static void reset() { pools.clear(); }
    static void disconnected(ServerPlayer player) { pools.remove(player.getUUID()); }
}
