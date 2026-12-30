package com.mars.serversidehorror;

import com.google.gson.Gson;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.level.ClipContext;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.util.RandomSource;
import java.util.stream.Collectors;

/** Palette and per-cell reveal times are shared with the preview gallery. */
public final class Jumpscares extends SessionPart {
    private record Cell(double x, double y, int c, int t, double r, double z) {}
    private record Design(int id, String name, int w, int h, double width, List<Cell> points) {}
    private static final Design[] DESIGNS = load();
    // Command IDs are also used by saved cycles. They outlive changes to the array order.
    private static final List<Integer> DEFAULTS = Arrays.stream(DESIGNS).map(Design::id).toList();
    private static final Map<String,Integer> NUMBERS = DEFAULTS.stream()
            .collect(Collectors.toUnmodifiableMap(String::valueOf, id -> id));
    private static final Map<UUID, Rotation> pools = new HashMap<>();
    static final SessionKey<Jumpscares> KEY = new SessionKey<>(Jumpscares::new);
    private final ServerPlayer viewer;
    private EventRun pending, showing;
    private Burst burst;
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
        if (run.cause == EventCause.MANUAL) return numbered(run, 0);
        if (!options().available()) return run.fail("No jumpscare output enabled.");
        var part = KEY.of(run.player);
        if (part.pending != null) return run.fail("Jumpscare already pending.");
        part.pending = run;
        part.elapsed = part.design = part.stable = part.retry = 0;
        part.anchor = run.player.getEyePosition();
        part.direction = run.player.getLookAngle().normalize();
        return run.queue();
    }

    static boolean numbered(EventRun run, int number) {
        var allowed = options().designs();
        if (!options().available() || number != 0 && !allowed.contains(number)) return run.fail("Design or effect disabled.");
        if (run.player.isRemoved() || run.player.connection == null) return false;
        var part = KEY.of(run.player);
        if (!options().particles()) {
            playCue(run.player);
            return true; // Audio-only cues do not spend a design.
        }
        int selected = number == 0 ? rotation(run.player).draw() : number;
        part.show(run, selected, new Burst(run.player, selected));
        return true;
    }

    private void show(EventRun run, int number, Burst effect) {
        if (showing != null) showing.cancel("Replaced by a new reveal.");
        design = 0;
        var pool = rotation(viewer);
        pool.shown(number);
        playCue(viewer);
        showing = run;
        burst = effect;
        run.start();
        advance();
        history(viewer).saveCycle(viewer.getUUID(), pool.snapshot());
    }

    private void advance() {
        if (burst != null && (!showing.valid() || burst.advance())) {
            if (showing.live()) showing.complete();
            showing = null;
            burst = null;
        }
    }

    @Override void tick() {
        advance();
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
        if (++stable < options().stableTicks() || retry-- > 0 || burst != null) return;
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
        var candidate = new Burst(viewer, design);
        if (!candidate.clearView()) {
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

    // A compiled dot is relative to the viewer's eyes, in blocks.
    private record Dot(double x, double y, double depth, DustParticleOptions dust, int count) {}
    private record Pattern(List<List<Dot>> frames) {}
    private static final int BEDROCK_FRAME_LIMIT = 192;

    private static Pattern compile(Design design, boolean original, boolean bedrock) {
        boolean layered = design.points.getFirst().r > 0;
        double distance = original ? 1.1 : layered ? 2.24 : 1.85;
        double pitch = Math.min(design.width / design.w, 1.37 / design.h) * distance / 1.1;
        double size = original ? 1 : pitch / .144;
        List<List<Dot>> frames = new ArrayList<>();
        for (Cell cell : design.points) {
            double depth = 1 + cell.z;
            double radius = layered ? size * cell.r * depth : size;
            var dust = new DustParticleOptions(cell.c, bedrock ? 1f : Math.clamp((float) radius, .17f, 3.5f));
            double x = cell.x * pitch * depth;
            double y = -cell.y * pitch * depth;
            double z = distance * depth;
            int count = layered ? (cell.r > 1.4 ? 9 : 5) : original ? (cell.c == 0xffffff ? 100 : 50) : 13;
            boolean renew = !layered && !original && cell.t <= 1;
            while (frames.size() <= (renew ? 5 : cell.t)) frames.add(new ArrayList<>());
            frames.get(cell.t).add(new Dot(x, y, z, dust, bedrock ? 1 : count));
            if (renew) frames.get(5).add(new Dot(x, y, z, dust, bedrock ? 1 : 8));
        }
        if (bedrock) {
            // Keep the full grid on the sparse masks. The layered designs overlap
            // heavily: merge nearby points in projected screen space before sampling.
            for (int t = 0; t < frames.size(); t++) {
                frames.set(t, simplify(frames.get(t), distance, pitch, layered));
            }
            // Geyser discards dust size. Fill wide areas with distinct nearby dots
            // only when the frame still has room after the original contours.
            List<List<Dot>> extra = new ArrayList<>();
            for (int t = 0; t < frames.size(); t++) extra.add(new ArrayList<>());
            for (Cell cell : design.points) {
                if (!original && cell.r < 1.45) continue;
                double scale = pitch * (1 + cell.z);
                double offset = original ? .32 : .31 * cell.r;
                var dust = new DustParticleOptions(cell.c, 1);
                int neighbors = original ? 4 : 2;
                double angle = original ? 0 : (cell.x + cell.y) * 2.4;
                for (int k = 0; k < neighbors; k++) {
                    double a = angle + k * 2 * Math.PI / neighbors;
                    extra.get(cell.t).add(new Dot((cell.x + offset * Math.cos(a)) * scale,
                            (-cell.y + offset * Math.sin(a)) * scale, distance * (1 + cell.z), dust, 1));
                }
            }
            for (int t = 0; t < frames.size(); t++) {
                var frame = frames.get(t);
                sampleInto(frame, extra.get(t), BEDROCK_FRAME_LIMIT - frame.size());
            }
        }
        return new Pattern(frames);
    }

    private record Grid(int x, int y) {}

    private static List<Dot> simplify(List<Dot> dots, double distance, double pitch, boolean layered) {
        if (!layered) return dots;
        Map<Grid, Dot> grid = new LinkedHashMap<>();
        for (Dot dot : dots) {
            double scale = distance / (dot.depth * pitch);
            var key = new Grid((int)Math.round(dot.x * scale), (int)Math.round(dot.y * scale));
            // Foreground features (pupils, highlights) take precedence over the backing.
            grid.merge(key, dot, (a, b) -> a.depth < b.depth ? a : b);
        }
        var result = new ArrayList<Dot>();
        sampleInto(result, List.copyOf(grid.values()), BEDROCK_FRAME_LIMIT);
        return result;
    }

    private static void sampleInto(List<Dot> frame, List<Dot> dots, int budget) {
        // Take samples across the whole list so the final rows and eyes survive the cap.
        int n = Math.min(budget, dots.size());
        for (int i = 0; i < n; i++) frame.add(dots.get((2 * i + 1) * dots.size() / (2 * n)));
    }

    private static Map<Integer,Pattern> patterns(boolean bedrock) {
        var patterns = new HashMap<Integer,Pattern>();
        for (var design : DESIGNS)
            patterns.put(design.id, compile(design, design.id == 1, bedrock));
        return Map.copyOf(patterns);
    }

    private static final class JavaPatterns { static final Map<Integer,Pattern> ALL = patterns(false); }
    private static final class BedrockPatterns { static final Map<Integer,Pattern> ALL = patterns(true); }

    private static final class Burst {
        final ServerPlayer player;
        final ServerLevel level;
        final Pattern pattern;
        final boolean bedrock;
        int age;

        Burst(ServerPlayer player, int id) {
            this.player = player;
            this.level = player.level();
            this.bedrock = GeyserPlayers.isBedrock(player.getUUID());
            this.pattern = (bedrock ? BedrockPatterns.ALL : JavaPatterns.ALL).get(id);
        }

        boolean clearView() {
            var eye = player.getEyePosition();
            var forward = player.getLookAngle().normalize();
            double yaw = Math.toRadians(player.getYRot());
            var right = new Vec3(-Math.cos(yaw),0,-Math.sin(yaw));
            var up = right.cross(forward).normalize();
            for (var frame : pattern.frames) for (var dot : frame) {
                Vec3 point = eye.add(forward.scale(dot.depth)).add(right.scale(dot.x)).add(up.scale(dot.y));
                if (level.clip(new ClipContext(eye,point,ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE,player)).getType() != HitResult.Type.MISS) return false;
            }
            return true;
        }

        boolean advance() {
            if (player.isRemoved() || player.level() != level || player.connection == null) return true;
            Vec3 forward = player.getLookAngle().normalize();
            double yaw = Math.toRadians(player.getYRot());
            Vec3 right = new Vec3(-Math.cos(yaw), 0, -Math.sin(yaw));
            Vec3 up = right.cross(forward).normalize();
            Vec3 eye = player.getEyePosition();
            boolean force = !bedrock && options().overrideLimiter();
            for (Dot dot : pattern.frames.get(age++)) {
                var pos = eye.add(forward.scale(dot.depth)).add(right.scale(dot.x)).add(up.scale(dot.y));
                // Only Java jumpscares bypass the client's Minimal particle setting.
                level.sendParticles(player, dot.dust, force, false, pos.x, pos.y, pos.z, dot.count, 0, 0, 0, 0);
            }
            return age == pattern.frames.size();
        }
    }
}
