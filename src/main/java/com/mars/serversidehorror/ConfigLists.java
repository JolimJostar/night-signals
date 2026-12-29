package com.mars.serversidehorror;

import java.util.List;

/** Defaults shared by the generated examples, documentation and runtime. */
final class ConfigLists {
    static final List<String> SIGNS = List.of(
            "GG\n \n \n ",
            " \nBehind you\n \n ",
            " \nBAF\n \n ",
            " \n \n \nGG",
            " \n \n \n ",
            "null\n \n \n ",
            "Help!\nNull is here!\nTell everyone\nabout me!",
            "Leave\n \n \n:)",
            "I am\nwatching\n \n ",
            " \nYou shouldn’t\nbe here\n ",
            "I saw what\nyou did\n \n ",
            "This world\nisn’t yours\n \n ",
            "You don’t\nbelong here\n \n ",
            "The door\nis open\n \n ",
            "It’s already\ninside\n \n ",
            "I was here\n \n \n ",
            "DO NOT\n \n \nFORGET",
            "DO NOT\n \nRUN\n ",
            " \nI can’t feel\nmy hands\n ",
            "It hurts to\nbreathe\n \n ",
            "Buried alive\n \n \n ",
            "Still here\n \n \n ",
            "EZ\n \n \n ",
            "Projekt_M\nwas here\n \n ",
            "I am from Mars\n \n \n ");
    static final List<Tuning.Guest> VISITORS = List.of(
            new Tuning.Guest("Projekt_M", List.of("BAF", "wusup", "Huh, wrong server", "Hello?",
                    "I want to play with you", "Want to be friends?")),
            new Tuning.Guest("MarsThePlanet_", List.of("Make a wish", "No eyes always watches")));
    static final List<String> HEADS = List.of(
            "Projekt_M",
            "MarsThePlanet_",
            "Filios14",
            "Ray857",
            "Harlock195",
            "MenT97",
            "DanTDM");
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
