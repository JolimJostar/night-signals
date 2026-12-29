package com.mars.serversidehorror;

import java.util.List;

/** Defaults shared by the generated examples, documentation and runtime. */
final class ConfigLists {
    static final List<Tuning.Guest> VISITORS = List.of(
            new Tuning.Guest("Projekt_M", List.of("BAF", "wusup", "Huh, wrong server", "Hello?",
                    "I want to play with you", "Want to be friends?")),
            new Tuning.Guest("MarsThePlanet_", List.of("Make a wish", "No eyes always watches")));
    static final List<String> SOUNDS = List.of(
            "minecraft:block.bell.resonate",
            "minecraft:block.bell.use",
            "minecraft:entity.splash_potion.break");

    // Older first-run configs wrote the entire library, in this order.
    static final List<String> OLD_DEFAULT_SOUNDS = List.of(
            "minecraft:block.bell.resonate",
            "minecraft:block.bell.use",
            "minecraft:entity.tnt.primed",
            "minecraft:entity.generic.explode",
            "minecraft:entity.creeper.primed",
            "minecraft:entity.arrow.hit",
            "minecraft:item.trident.hit_ground",
            "minecraft:entity.polar_bear.ambient",
            "minecraft:entity.polar_bear.ambient_baby",
            "minecraft:item.crossbow.hit",
            "minecraft:entity.polar_bear.death",
            "minecraft:entity.polar_bear.warning",
            "minecraft:entity.dragon_fireball.explode",
            "minecraft:entity.splash_potion.break",
            "minecraft:entity.ghast.scream",
            "minecraft:entity.allay.death");
}
