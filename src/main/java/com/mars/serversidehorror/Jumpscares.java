package com.mars.serversidehorror;

import com.google.gson.Gson;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.IntStream;

/** Palette and per-cell reveal times are shared with the preview gallery. */
public final class Jumpscares {
    private record Cell(double x, double y, int c, int t) {}
    private record Design(String name, int w, int h, double width, List<Cell> points) {}
    private static final Design[] DESIGNS = load();
    private static final List<Integer> ALL = IntStream.rangeClosed(1, DESIGNS.length).boxed().toList();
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

    public static int count() { return DESIGNS.length; }

    public static final class Rotation {
        private List<Integer> choices = ALL;
        private final ArrayDeque<Integer> remaining = new ArrayDeque<>();
        private int previous;

        public int next() {
            if (remaining.isEmpty()) {
                List<Integer> draw = new ArrayList<>(choices);
                Collections.shuffle(draw);
                if (draw.size() > 1 && draw.getFirst() == previous)
                    Collections.swap(draw, 0, 1);
                remaining.addAll(draw);
            }
            return previous = remaining.removeFirst();
        }

        public boolean set(String input) {
            var ids = new LinkedHashSet<Integer>();
            if (input.trim().equalsIgnoreCase("all")) ids.addAll(ALL);
            else for (String token : input.trim().split("[,\\s]+")) {
                if (!token.matches("[1-8]")) return false;
                ids.add(Integer.parseInt(token));
            }
            if (ids.isEmpty()) return false;
            choices = List.copyOf(ids);
            remaining.clear();
            return true;
        }
    }

    private static Rotation rotation(ServerPlayer player) {
        return pools.computeIfAbsent(player.getUUID(), key -> new Rotation());
    }

    public static int setPool(ServerPlayer player, String input) {
        var pool = rotation(player);
        if (!pool.set(input)) {
            player.sendSystemMessage(Component.literal("Choose 1 through 8, or all. Example: /horror jumpscare pool 2 4 7"));
            return 0;
        }
        player.sendSystemMessage(Component.literal("Your jumpscares for this session: " + pool.choices));
        return 1;
    }

    public static int show(ServerPlayer player, int number) {
        var pool = rotation(player);
        if (number == 0) number = pool.next();
        else {
            if (number < 1 || number > count()) return 0;
            pool.previous = number;
            pool.remaining.remove(number);
        }
        var level = player.level();
        level.playSound(null, player.getOnPos(), SoundEvents.AMBIENT_CAVE.value(), SoundSource.AMBIENT, 1, 1);
        var burst = new Burst(player, DESIGNS[number - 1], number == 1);
        active.remove(player.getUUID());
        if (!burst.advance()) active.put(player.getUUID(), burst);
        return 1;
    }

    public static void tick() { active.values().removeIf(Burst::advance); }
    public static void stop() { active.clear(); }
    public static void reset() { stop(); pools.clear(); }

    private static final class Burst {
        final ServerPlayer player;
        final ServerLevel level;
        final Design design;
        final boolean original;
        int age;

        Burst(ServerPlayer player, Design design, boolean original) {
            this.player = player;
            this.level = player.level();
            this.design = design;
            this.original = original;
        }

        boolean advance() {
            if (player.isRemoved() || player.level() != level || player.connection == null) return true;
            Vec3 forward = player.getLookAngle().normalize();
            double yaw = Math.toRadians(player.getYRot());
            Vec3 right = new Vec3(-Math.cos(yaw), 0, -Math.sin(yaw));
            Vec3 up = right.cross(forward).normalize();
            double distance = original ? 1.1 : 1.85;
            Vec3 center = player.getEyePosition().add(forward.scale(distance));
            double pitch = Math.min(design.width / design.w, 1.37 / design.h) * distance / 1.1;
            float size = original ? 1f : (float)(pitch / .144);
            boolean done = true;
            for (Cell cell : design.points) {
                // Dust lifetimes shrink with cell size. Renew the early wave at the reveal.
                boolean renew = !original && cell.t <= 1;
                if (cell.t > age || (renew && age < 5)) done = false;
                if (cell.t != age && !(renew && age == 5)) continue;
                var dust = new DustParticleOptions(cell.c, size);
                var pos = center.add(right.scale(cell.x * pitch)).add(up.scale(-cell.y * pitch));
                int count = original ? (cell.c == 0xffffff ? 100 : 50) : (cell.t == age ? 13 : 8);
                level.sendParticles(player, dust, false, false, pos.x, pos.y, pos.z, count, 0, 0, 0, 0);
            }
            age++;
            return done;
        }
    }

    private Jumpscares() {}
}

