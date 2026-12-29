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
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

/** Palette and per-cell reveal times are shared with the preview gallery. */
public final class Jumpscares {
    private record Cell(double x, double y, int c, int t, double r, double z) {}
    private record Design(int id, String name, int w, int h, double width, List<Cell> points) {}
    private static final Design[] DESIGNS = load();
    // Command IDs are also used by saved cycles. They outlive changes to the array order.
    private static final List<Integer> DEFAULTS = Arrays.stream(DESIGNS).map(Design::id).toList();
    private static final Map<String,Integer> NUMBERS = DEFAULTS.stream()
            .collect(Collectors.toUnmodifiableMap(String::valueOf, id -> id));
    private static final Map<UUID, Rotation> pools = new HashMap<>();
    private static final Map<UUID, Burst> active = new HashMap<>();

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
        private List<Integer> choices = DEFAULTS;
        private final Set<Integer> seen = new LinkedHashSet<>();
        private final Set<Integer> customSeen = new LinkedHashSet<>();
        private int previous;

        public Rotation() { this(SavedDataHorror.ScareCycle.EMPTY); }

        public Rotation(SavedDataHorror.ScareCycle saved) {
            previous = DEFAULTS.contains(saved.previous()) ? saved.previous() : 0;
            seen.addAll(saved.seen());
            seen.retainAll(DEFAULTS);
            if (seen.size() == DEFAULTS.size()) seen.clear();
        }

        public SavedDataHorror.ScareCycle snapshot() {
            return new SavedDataHorror.ScareCycle(List.copyOf(seen), previous);
        }

        public int next() { return shown(draw()); }

        private int draw() {
            List<Integer> unseen = new ArrayList<>(choices);
            unseen.removeAll(choices.equals(DEFAULTS) ? seen : customSeen);
            // At a cycle boundary every design is unseen, but avoid an immediate repeat.
            if (unseen.size() > 1) unseen.remove(Integer.valueOf(previous));
            return unseen.get(ThreadLocalRandom.current().nextInt(unseen.size()));
        }

        // A numbered command also counts, including the very first scare of a cycle.
        public int shown(int id) {
            if (!DEFAULTS.contains(id)) return 0;
            if (seen.add(id) && seen.size() == DEFAULTS.size()) seen.clear();
            if (!choices.equals(DEFAULTS) && choices.contains(id) && customSeen.add(id)
                    && customSeen.size() == choices.size()) customSeen.clear();
            previous = id;
            return id;
        }

        public boolean set(String input) {
            var ids = new LinkedHashSet<Integer>();
            if (input.trim().equalsIgnoreCase("default") || input.trim().equalsIgnoreCase("all")) ids.addAll(DEFAULTS);
            else for (String token : input.trim().split("[,\\s]+")) {
                Integer id = NUMBERS.get(token);
                if (id == null) return false;
                ids.add(id);
            }
            if (ids.isEmpty()) return false;
            if (ids.size() == choices.size() && ids.containsAll(choices)) return true;
            choices = ids.size() == DEFAULTS.size() && ids.containsAll(DEFAULTS) ? DEFAULTS : List.copyOf(ids);
            customSeen.clear();
            return true;
        }
    }

    private static SavedDataHorror history(ServerPlayer player) {
        return player.level().getServer().overworld().getDataStorage().computeIfAbsent(SavedDataHorror.TYPE);
    }

    private static Rotation rotation(ServerPlayer player) {
        return pools.computeIfAbsent(player.getUUID(), key -> new Rotation(history(player).cycle(key)));
    }

    public static int setPool(ServerPlayer player, String input) {
        var pool = rotation(player);
        if (!pool.set(input)) {
            player.sendSystemMessage(Component.literal("Choose from " + DEFAULTS + ", default, or all. Try /horror jumpscare pool 1 4 7"));
            return 0;
        }
        PlayerEvents.of(player).events.redraw();
        player.sendSystemMessage(Component.literal("Your jumpscares for this session: " + pool.choices));
        return 1;
    }

    private static void playCue(ServerPlayer player) {
        // 26.3 caps each sound at 1. Bundle two layers with one seed so the
        // client picks the same cave sample and starts both on the same tick.
        var pos = Vec3.atCenterOf(player.getOnPos());
        long seed = CommonClass.random.nextLong();
        var cue = SoundEvents.AMBIENT_CAVE;
        player.connection.send(new ClientboundBundlePacket(List.of(
                new ClientboundSoundPacket(cue, SoundSource.AMBIENT, pos.x, pos.y, pos.z, 1f, 1f, seed),
                new ClientboundSoundPacket(cue, SoundSource.AMBIENT, pos.x, pos.y, pos.z, 0.5f, 1f, seed))));
    }

    /** Only automatic scares wait. A blocked view never spends a rotation entry. */
    static final class Pending {
        private Vec3 anchor, direction;
        private int stable, retry, design;

        boolean tryShow(ServerPlayer player) {
            Vec3 eye = player.getEyePosition(), look = player.getLookAngle().normalize();
            if (anchor == null || eye.distanceToSqr(anchor) > 0.0009 || direction.dot(look) < 0.99985) {
                anchor = eye;
                direction = look;
                stable = retry = 0;
                return false;
            }
            if (++stable < 6 || retry-- > 0 || active.containsKey(player.getUUID())) return false;
            retry = 9;
            if (design == 0) design = rotation(player).draw();
            var burst = new Burst(player, design);
            if (!burst.clearView()) return false;
            return show(player,design) == 1;
        }

        void redraw() { design = 0; }
    }

    public static int show(ServerPlayer player, int number) {
        if (player.isRemoved() || player.connection == null || (number != 0 && !DEFAULTS.contains(number))) return 0;
        PlayerEvents.of(player).events.redraw();
        var pool = rotation(player);
        number = number == 0 ? pool.next() : pool.shown(number);
        playCue(player);
        var burst = new Burst(player, number);
        active.remove(player.getUUID());
        if (!burst.advance()) active.put(player.getUUID(), burst);
        history(player).saveCycle(player.getUUID(), pool.snapshot());
        return 1;
    }

    public static void tick() { active.values().removeIf(Burst::advance); }
    public static void stop(ServerPlayer player) { active.remove(player.getUUID()); }
    public static void stop() { active.clear(); }
    public static void reset() { stop(); pools.clear(); }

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
            for (Dot dot : pattern.frames.get(age++)) {
                var pos = eye.add(forward.scale(dot.depth)).add(right.scale(dot.x)).add(up.scale(dot.y));
                // Only Java jumpscares bypass the client's Minimal particle setting.
                level.sendParticles(player, dot.dust, !bedrock, false, pos.x, pos.y, pos.z, dot.count, 0, 0, 0, 0);
            }
            return age == pattern.frames.size();
        }
    }
    private Jumpscares() {}
}

