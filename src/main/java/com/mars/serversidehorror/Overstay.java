package com.mars.serversidehorror;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** One 48-block segment at a time. A pursuit survives leaving its original room. */
final class Overstay extends SessionPart {
    static final SessionKey<Overstay> KEY = new SessionKey<>(Overstay::new);
    private final ServerPlayer player;
    private EventRun run;
    private int x, z, outside, rest, nextFlash;
    int age;
    private RoomLights lights;
    ShadowPursuit shadow;

    private Overstay(ServerPlayer player) { this.player = player; }

    static boolean request(EventRun run, java.util.function.BiFunction<Integer,Integer,
                           java.util.List<net.minecraft.core.BlockPos>> fixtures) {
        var room = KEY.of(run.player);
        if (room.age < 600 || room.run != null) return run.fail("No suitable conditions.");
        room.run = run;
        room.lights = new RoomLights(run.player,fixtures.apply(room.x,room.z));
        room.lights.show(600);
        return run.start();
    }

    @Override void tick() {
        if (run != null && (!run.valid() || player.isSpectator())) reset(true);
    }

    boolean advance() {
        if (rest > 0) { rest--; return false; }
        int rx = Math.floorDiv(player.getBlockX(),48), rz = Math.floorDiv(player.getBlockZ(),48);
        if (age == 0) { x=rx; z=rz; }
        if (rx != x || rz != z) {
            if (++outside == 200) {
                if (shadow == null) { reset(true); return false; }
                restore(true);
            }
            if (shadow == null) return false;
        } else outside = 0;
        age++;
        if (lights != null) lights.show(age);
        if (run == null) return age >= 600;
        if (age >= 2400) {
            if (shadow == null) shadow = new ShadowPursuit(player);
            if (shadow.tick()) {
                player.sendSystemMessage(Component.literal(Text.pick("The Forgotten caught you.", "Забытый поймал тебя.")));
                reset(true);
                rest = 1200;
            }
        }
        return false;
    }

    boolean blackout() { return lights != null && age >= 1200; }

    boolean escalated() { return run != null && age >= 1800; }

    boolean flashDue() {
        if (!escalated() || outside > 0 || shadow != null || age < nextFlash) return false;
        // Compress the three increasing rates into the approved 30-second window.
        int delay = age < 2000 ? 120 + run.random.nextInt(61)
                : age < 2200 ? 70 + run.random.nextInt(41) : 45 + run.random.nextInt(26);
        nextFlash = age + delay;
        return true;
    }

    private void restore(boolean connected) {
        if (lights != null && connected && player.level() == lights.world) lights.restore();
        lights = null;
    }

    private void reset(boolean connected) {
        restore(connected);
        if (shadow != null) shadow.remove();
        shadow = null;
        age = outside = nextFlash = 0;
        if (run != null && run.live()) run.complete();
        run = null;
    }

    @Override void stop(boolean connected) {
        if (run != null) run.cancel("Session ended.");
        reset(connected);
    }
}
