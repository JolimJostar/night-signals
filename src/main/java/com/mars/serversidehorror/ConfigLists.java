package com.mars.serversidehorror;

import java.util.List;

/** Defaults shared by the generated examples, documentation and runtime. */
final class ConfigLists {
    static final String GROUP_SIGN = "There were {player count}\n{player names}\n{player names}\n{player names}";
    static final String COMPANY_SIGN = "\nI thought you\nwere alone,\n{player}";
    static final String ALONE_SIGN = "\n{player}\nOnly you remain";
    static final String TELL_SIGN = "Tell\n{player},\nI waited";
    static final List<String> OPEN_ENTRANCE = List.of("\nThe door was open\n ", "\nYou left the\ndoor open");
    static final List<String> INDOORS = List.of("\nI’m inside\n ", "\nI like it\nhere");
    static final List<String> ENTRANCE = List.of("\nWelcome back", "\nYou came back.\nI waited.");

    // Preserve the ordered settings signature for existing stock configs. Placement filters it by site.
    static final List<String> SIGNS = List.of(
            " \n \n \n ",
            OPEN_ENTRANCE.getFirst(),
            INDOORS.getFirst(),
            "\nDon’t run away",
            "\nI’m still here",
            INDOORS.getLast(),
            OPEN_ENTRANCE.getLast(),
            ENTRANCE.getFirst(),
            "Last time\nyou paid more\nattention",
            GROUP_SIGN,
            COMPANY_SIGN,
            ALONE_SIGN,
            TELL_SIGN,
            ENTRANCE.getLast());
    static final List<String> BED_SIGNS = List.of("\nWhy did you move\nthe bed?");
    static final List<String> LOGOUT_SIGNS = List.of("\nYou vanished here");

    // Read-only signature of the full, pre-0.5.7 default list.
    static final List<String> OLD_DEFAULT_SIGNS = List.of(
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
