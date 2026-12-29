package com.mars.serversidehorror;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;

/** The old operator-only arbitrary sound list has no relation to the shoreline event. */
final class SoundList {
    static boolean request(EventRun run) { return request(run, 0); }

    static boolean request(EventRun run, int radius) {
        if (!ScanBudget.radius(0, radius)) return run.fail("Invalid sound radius.");
        var options = run.id.options(Tuning.Sounds.class);
        if (options.sounds().isEmpty()) return run.fail("Sound list empty.");
        var id = Identifier.tryParse(options.sounds().get(run.random.nextInt(options.sounds().size())));
        var sound = id == null ? null : BuiltInRegistries.SOUND_EVENT.getValue(id);
        if (sound == null) return run.fail("Unknown sound.");
        var pos = run.player.getOnPos().offset(offset(run, radius), offset(run, radius), offset(run, radius));
        PrivateSound.sound(run.player, pos, sound, SoundSource.AMBIENT, options.volume(), options.pitch());
        return true;
    }

    private static int offset(EventRun run, int radius) { return radius == 0 ? 0 : run.random.nextInt(radius * 2) - radius; }
}
