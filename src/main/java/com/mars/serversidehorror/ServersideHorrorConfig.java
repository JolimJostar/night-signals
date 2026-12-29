package com.mars.serversidehorror;

import com.google.common.collect.Lists;

import java.util.List;

public class ServersideHorrorConfig {
    public static boolean backrooms_extra_layouts = true;
    public static int grace_period = 3;
    public static boolean grace_period_applies_to_traps = true;

    public static int herobrine_starer_chance = 120000;
    public static boolean herobrine_starer_enable = true;

    public static boolean stuck_door_enable = true;
    public static int stuck_door_chance = 200;
    public static int stuck_door_cooldown_seconds = 1800;

    public static int fake_joiner_chance = 720000;
    public static boolean fake_joiner_enable = true;

    public static int jumpscare_chance = 1080000;
    public static boolean jumpscare_enable = true;

    public static int long_night_chance = 75;
    public static boolean long_night_enable = true;

    public static boolean haunted_doors_enable = true;
    public static int door_unload_chance = 500;
    public static int door_reopen_chance = 250;
    public static boolean haunted_chests_enable = true;
    public static int haunted_chest_chance = 72000;

    public static int break_torches_chance = 720000;
    public static boolean break_torches_enable = true;

    public static int replace_torches_chance = 720000;
    public static boolean replace_torches_enable = true;

    public static int random_lightning_chance = 1800000;
    public static boolean random_lightning_enable = true;

    public static int fake_mining_chance = 500000;
    public static boolean fake_mining_enable = true;

    public static int mimic_steps_chance = 720000;
    public static boolean mimic_steps_enable = true;
    public static boolean escalation_enable = true;
    public static int escalation_grace_seconds = 300;

    public static int fake_steps_chance = 500000;
    public static boolean fake_steps_enable = true;

    public static int setting_up_new_traps_chance = 1500000;
    public static boolean setting_up_new_traps_enable = true;

    public static int burn_down_house_chance_per_wake_up = 100;
    public static boolean burn_down_house_enable = false;

    public static int joining_on_bedrock_chance = 70;
    public static boolean joining_on_bedrock_enable = false;

    public static int joining_in_dungeon_chance = 140;
    public static boolean joining_in_dungeon_enable = true;

    public static int removing_leaves_chance = 2000000;
    public static boolean removing_leaves_enable = false;

    public static int random_signs_chance = 500000;
    public static boolean random_signs_enable = true;
    public static List<String> random_signs_texts = Lists.newArrayList("GG\n \n \n ",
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

    public static int random_fake_joiner_chance = 720000;
    public static boolean random_fake_joiner_enable = true;
    public static List<String> random_fake_joiner_list = Lists.newArrayList("Projekt_M;BAF;wusup;Huh, wrong server;Hello?;I want to play with you;Want to be friends?",
            "MarsThePlanet_;Make a wish;No eyes always watches");

    public static int starer_chance = 420000;
    public static boolean starer_enable = true;
    public static List<String> starer_list = Lists.newArrayList("Projekt_M", "Filios14", "Ray857", "Harlock195", "MenT97", "DanTDM");

    public static int random_starer_chance = 420000;
    public static boolean random_starer_enable = true;

    public static int heads_from_list_chance = 800000;
    public static boolean heads_from_list_enable = true;
    public static List<String> heads_from_list_list = Lists.newArrayList("Projekt_M", "MarsThePlanet_", "Filios14", "Ray857", "Harlock195", "MenT97", "DanTDM");

    public static int scary_sound_chance = 1000000;
    public static boolean scary_sound_enable = true;
    public static List<String> scary_sound_list = Lists.newArrayList(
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

    public static int random_heads_chance = 800000;
    public static boolean random_heads_enable = true;

    public static boolean old_villages_enable = true;
    public static boolean traps_enable = true;
}
