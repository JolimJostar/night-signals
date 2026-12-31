package com.mars.serversidehorror;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Monster;

/** One opaque group per player's life. A released wave can outlive both its session and its chunks. */
final class HordeRoster {
    private static final String WAVE = "night_signals.wave";
    private static final String PREFIX = "night_signals.horde.";
    private static final Pattern GROUP = Pattern.compile(Pattern.quote(PREFIX)
            + "[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}");
    private final Map<String, String> groups;
    private final Map<String, Set<Monster>> live = new HashMap<>();
    private final Runnable changed;

    HordeRoster(Map<String, String> saved, Runnable changed) {
        groups = new HashMap<>(saved);
        groups.values().forEach(this::members);
        this.changed = changed;
    }

    Map<String, String> saved() { return Collections.unmodifiableMap(groups); }

    // Loaded entities can disappear without a death callback. Never pin their levels in saved data.
    private Set<Monster> members(String tag) {
        return live.computeIfAbsent(tag, ignored -> Collections.newSetFromMap(new WeakHashMap<>()));
    }

    private static String group(Monster mob) {
        if (!mob.entityTags().contains(WAVE)) return null;
        String found = null;
        for (var tag : mob.entityTags()) {
            if (!tag.startsWith(PREFIX)) continue;
            if (found != null || !GROUP.matcher(tag).matches()) return null;
            found = tag;
        }
        return found;
    }

    static boolean marked(Entity entity) {
        return entity instanceof Monster mob && group(mob) != null;
    }

    boolean enlist(UUID player, Monster mob, Predicate<Monster> spawn) {
        for (var tag : mob.entityTags()) if (tag.startsWith(PREFIX)) return false;
        var owner = player.toString();
        var tag = groups.get(owner);
        boolean first = tag == null;
        if (first) tag = PREFIX + UUID.randomUUID();
        else if (!GROUP.matcher(tag).matches()) return false;
        if (!mob.addTag(WAVE)) return false;
        boolean inserted = false;
        try {
            inserted = mob.addTag(tag) && spawn.test(mob);
            if (!inserted) return false;
        } finally {
            if (!inserted) {
                mob.removeTag(tag);
                mob.removeTag(WAVE);
            }
        }
        if (first) {
            groups.put(owner, tag);
            changed.run();
        }
        members(tag).add(mob);
        return true;
    }

    boolean resume(Monster mob) {
        var tag = group(mob);
        if (tag == null) return true; // No ownership, no authority to discard the entity.
        var members = live.get(tag);
        if (members == null) return false;
        members.add(mob);
        return true;
    }

    List<Monster> survivors(UUID player) {
        var tag = groups.get(player.toString());
        if (tag == null) return List.of();
        return members(tag).stream().filter(m -> m.isAlive() && tag.equals(group(m))).toList();
    }

    void clear(UUID player) {
        var tag = groups.remove(player.toString());
        if (tag == null) return;
        changed.run();
        var members = live.remove(tag);
        if (members == null) return;
        for (var mob : List.copyOf(members))
            if (mob.isAlive() && tag.equals(group(mob))) Horde.retire(mob, player);
    }
}
