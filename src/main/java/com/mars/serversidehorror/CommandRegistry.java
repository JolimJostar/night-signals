package com.mars.serversidehorror;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.SavedDataStorage;

import java.util.ArrayList;
import java.util.Collection;

import static com.mars.serversidehorror.CommonClass.*;
import static net.minecraft.commands.Commands.literal;

public class CommandRegistry {

    private static Collection<ServerPlayer> audience(CommandSourceStack source) {
        return source.getPlayer() == null ? source.getServer().getPlayerList().getPlayers()
                : java.util.List.of(source.getPlayer());
    }

    private static int spawnWatchers(CommandSourceStack source, Collection<ServerPlayer> targets,
                                     String name, int radius, boolean hidden) {
        if (WatcherAppearance.excluded(name)) {
            source.sendFailure(Component.literal("That skin is disabled for watchers and starers."));
            return 0;
        }
        int placed = 0;
        for (var player : targets) if (spawnFakePlayer(player,name,radius,hidden)) placed++;
        if (placed == 0) {
            source.sendFailure(Component.literal("No hidden watcher route away from the crosshair. Try a wall corner more than 12 blocks away to one side."));
            return 0;
        }
        String result = "Spawned a watcher for " + placed + " of " + targets.size() + " players.";
        source.sendSuccess(() -> Component.literal(result), true);
        return placed;
    }

    public static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {

        dispatcher.register(
                literal("listFakeJoiner")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .executes(ctx -> {
                            int i = 0;
                            for (ServerPlayer viewer : audience(ctx.getSource())) {
                                for (ServerPlayer fakeJoiner : PlayerEvents.of(viewer).visitors()) {
                                    Component entry = Component.literal("").append(Component.literal(i + ".)").withStyle(ChatFormatting.BOLD).withStyle(ChatFormatting.GREEN)).append(
                                                    Component.literal(" Viewer: " + viewer.getScoreboardName() + " Name: ").withStyle(ChatFormatting.BOLD)).append(
                                                    Component.literal(fakeJoiner.getScoreboardName())).append(
                                                    Component.literal(", UUID: ").withStyle(ChatFormatting.BOLD)).append(
                                                    Component.literal(fakeJoiner.getStringUUID()+ " "))
                                            .append(
                                                    Component.literal("[REMOVE]")
                                                            .withStyle(ChatFormatting.RED)
                                                            .withStyle((style -> style
                                                                    .withClickEvent(new ClickEvent.RunCommand("/removeFakeJoiner " + fakeJoiner.getStringUUID()))
                                                                    .withHoverEvent(new HoverEvent.ShowText(Component.literal("Make this fake player leave")))
                                                            ))
                                            );

                                    ctx.getSource().sendSystemMessage(entry);
                                    i++;
                                }
                            }

                            String successMsg = i + " fake players were found";

                            ctx.getSource().sendSuccess(() -> Component.literal(successMsg), true);

                            return 1;
                        }));

        dispatcher.register(
                literal("removeFakeJoiner")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("fakesUUID", StringArgumentType.word())
                                .executes(ctx -> {
                                    String fakesUUID = StringArgumentType.getString(ctx, "fakesUUID");
                                    for (ServerPlayer viewer : audience(ctx.getSource())) {
                                        for (ServerPlayer fakeJoiner : PlayerEvents.of(viewer).visitors()) {
                                            if (fakeJoiner.getStringUUID().equals(fakesUUID)) {
                                                PlayerEvents.of(viewer).dismiss(fakeJoiner);
                                                ctx.getSource().sendSuccess(() -> Component.literal("Removed fake joiner with uuid " + fakesUUID), true);
                                                return 1;
                                            }
                                        }
                                    }

                                    ctx.getSource().sendSuccess(() -> Component.literal("Did not find fake joiner with uuid " + fakesUUID), true);
                                    return 0;
                                })));

        dispatcher.register(
                literal("addFakeJoiner")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("fakesName", StringArgumentType.word())
                                .executes(ctx -> {
                                    String fakesName = StringArgumentType.getString(ctx, "fakesName");
                                    long count = audience(ctx.getSource()).stream()
                                            .filter(viewer -> addFakeJoiner(viewer,fakesName,false)).count();
                                    if (count==0) {
                                        ctx.getSource().sendFailure(Component.literal("No eligible viewers for this name."));
                                        return 0;
                                    }
                                    ctx.getSource().sendSuccess(() -> Component.literal(
                                            "Added " + fakesName + " to TAB for " + count + " viewer(s)."),true);
                                    return 1;
                                })));

        dispatcher.register(
                literal("spawnFakePlayer")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("targets", EntityArgument.players())
                                .then(Commands.argument("fakesName", StringArgumentType.word())
                                        .then(Commands.argument("radius", IntegerArgumentType.integer(0))
                                                .then(Commands.argument("hideNametag", BoolArgumentType.bool())
                                                        .executes(ctx -> {
                                                            Collection<ServerPlayer> targets = EntityArgument.getPlayers(ctx, "targets");
                                                            String fakesName = StringArgumentType.getString(ctx, "fakesName");
                                                            int radius = IntegerArgumentType.getInteger(ctx, "radius");
                                                            boolean hideNametag = BoolArgumentType.getBool(ctx, "hideNametag");
                                                            return spawnWatchers(ctx.getSource(), targets, fakesName, radius, hideNametag);
                                                        }))))));

        dispatcher.register(
                literal("spawnFakePlayer")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .executes(ctx -> {
                            Collection<ServerPlayer> targets = ctx.getSource().getServer().getPlayerList().getPlayers();
                            return spawnWatchers(ctx.getSource(), targets, null, 40, true);
                        }));

        dispatcher.register(
                literal("hitPlayerLightning")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("targets", EntityArgument.players())
                                .executes(ctx -> {
                                    Collection<ServerPlayer> targets = EntityArgument.getPlayers(ctx, "targets");
                                    targets.forEach(target -> PlayerEvents.of(target).lightning = true);
                                    ctx.getSource().sendSuccess(() -> Component.literal("Queued cosmetic lightning for open sky"), true);
                                    return 1;
                                })));

        dispatcher.register(
                literal("particleJumpScare")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("targets", EntityArgument.players())
                                .executes(ctx -> {
                                    Collection<ServerPlayer> targets = EntityArgument.getPlayers(ctx, "targets");
                                    targets.forEach(target -> PlayerEvents.of(target).events.requestScare());
                                    ctx.getSource().sendSuccess(() -> Component.literal("Queued jumpscares for a steady, unobstructed view"), true);
                                    return 1;
                                })));

        dispatcher.register(
                literal("setLongNight")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .executes(ctx -> {
                            MinecraftServer server = ctx.getSource().getServer();
                            ServerLevel level = server.overworld();
                            if (!NightClock.freeze(level)) return 0;
                            ctx.getSource().sendSuccess(() -> Component.literal("Set Long Night"), true);
                            return 1;
                        }));

        dispatcher.register(
                literal("breakTorches")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("targets", EntityArgument.players())
                                .then(Commands.argument("minRadius", IntegerArgumentType.integer(0))
                                        .then(Commands.argument("maxRadius", IntegerArgumentType.integer(0))
                                                .executes(ctx -> {
                                                    Collection<ServerPlayer> targets = EntityArgument.getPlayers(ctx, "targets");
                                                    int minRadius = IntegerArgumentType.getInteger(ctx, "minRadius");
                                                    int maxRadius = IntegerArgumentType.getInteger(ctx, "maxRadius");
                                                    targets.forEach(target -> breakTorches(target, minRadius, maxRadius));
                                                    ctx.getSource().sendSuccess(() -> Component.literal("Broke torches near players"), true);
                                                    return 1;
                                                })))));

        dispatcher.register(
                literal("replaceTorches")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("targets", EntityArgument.players())
                                .then(Commands.argument("minRadius", IntegerArgumentType.integer(0))
                                        .then(Commands.argument("maxRadius", IntegerArgumentType.integer(0))
                                                .executes(ctx -> {
                                                    Collection<ServerPlayer> targets = EntityArgument.getPlayers(ctx, "targets");
                                                    int minRadius = IntegerArgumentType.getInteger(ctx, "minRadius");
                                                    int maxRadius = IntegerArgumentType.getInteger(ctx, "maxRadius");
                                                    targets.forEach(target -> replaceTorches(target, minRadius, maxRadius));
                                                    ctx.getSource().sendSuccess(() -> Component.literal("Replaced torches near players with redstone torches"), true);
                                                    return 1;
                                                })))));

        dispatcher.register(
                literal("fakeMining")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("targets", EntityArgument.players())
                                .executes(ctx -> {
                                    Collection<ServerPlayer> targets = EntityArgument.getPlayers(ctx, "targets");
                                    int started = (int)targets.stream().filter(CommonClass::fakeMining).count();
                                    ctx.getSource().sendSuccess(() -> Component.literal("Started mining for " + started + " player(s)"), true);
                                    return started;
                                })));

        dispatcher.register(
                literal("fakeSteps")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("targets", EntityArgument.players())
                                .executes(ctx -> {
                                    Collection<ServerPlayer> targets = EntityArgument.getPlayers(ctx, "targets");
                                    int started = (int)targets.stream().filter(CommonClass::fakeSteps).count();
                                    ctx.getSource().sendSuccess(() -> Component.literal("Started footsteps for " + started + " player(s)"), true);
                                    return started;
                                })));

        dispatcher.register(
                literal("setupNewTrap")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("targets", EntityArgument.players())
                                .executes(ctx -> {
                                    Collection<ServerPlayer> targets = EntityArgument.getPlayers(ctx, "targets");

                                    targets.forEach(target -> placeSmallTrap(target));
                                    ctx.getSource().sendSuccess(() -> Component.literal("A new trap will be set up near these players"), true);
                                    return 1;
                                })));

        dispatcher.register(
                literal("startRandomFire")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("targets", EntityArgument.players())
                                .then(Commands.argument("radius", IntegerArgumentType.integer(0))
                                        .executes(ctx -> {
                                            Collection<ServerPlayer> targets = EntityArgument.getPlayers(ctx, "targets");
                                            int radius = IntegerArgumentType.getInteger(ctx, "radius");
                                            targets.forEach(target -> startFire(target, radius));
                                            ctx.getSource().sendSuccess(() -> Component.literal("A random fire will be started near these players"), true);
                                            return 1;
                                        }))));

        dispatcher.register(
                literal("removeLeaves")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("targets", EntityArgument.players())
                                .then(Commands.argument("maxRadius", IntegerArgumentType.integer(0))
                                        .then(Commands.argument("minRadius", IntegerArgumentType.integer(0))
                                                .executes(ctx -> {
                                                    Collection<ServerPlayer> targets = EntityArgument.getPlayers(ctx, "targets");
                                                    int maxRadius = IntegerArgumentType.getInteger(ctx, "maxRadius");
                                                    int minRadius = IntegerArgumentType.getInteger(ctx, "minRadius");
                                                    targets.forEach(target -> removeLeaves(target, maxRadius, minRadius));
                                                    ctx.getSource().sendSuccess(() -> Component.literal("Leaves will be removed around players"), true);
                                                    return 1;
                                                })))));

        dispatcher.register(
                literal("placeSign")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("targets", EntityArgument.players())
                                .then(Commands.argument("maxRadius", IntegerArgumentType.integer(0))
                                        .then(Commands.argument("minRadius", IntegerArgumentType.integer(0))
                                                .executes(ctx -> {
                                                    Collection<ServerPlayer> targets = EntityArgument.getPlayers(ctx, "targets");
                                                    int maxRadius = IntegerArgumentType.getInteger(ctx, "maxRadius");
                                                    int minRadius = IntegerArgumentType.getInteger(ctx, "minRadius");
                                                    for(ServerPlayer target : targets){
                                                        boolean canPlace = placeSign(target, maxRadius, minRadius);
                                                        if(canPlace)
                                                            ctx.getSource().sendSuccess(() -> Component.literal("Placed a sign near player " + target.getName().getString()), true);
                                                        else
                                                            ctx.getSource().sendSuccess(() -> Component.literal("Couldn't place a sign near player " + target.getName().getString()), true);
                                                    }
                                                    return 1;
                                                })))));

        dispatcher.register(
                literal("placeHead")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("targets", EntityArgument.players())
                                .then(Commands.argument("name", StringArgumentType.word())
                                        .then(Commands.argument("maxRadius", IntegerArgumentType.integer(0))
                                                .then(Commands.argument("minRadius", IntegerArgumentType.integer(0))
                                                        .executes(ctx -> {
                                                            Collection<ServerPlayer> targets = EntityArgument.getPlayers(ctx, "targets");
                                                            String name = StringArgumentType.getString(ctx, "name");
                                                            int maxRadius = IntegerArgumentType.getInteger(ctx, "maxRadius");
                                                            int minRadius = IntegerArgumentType.getInteger(ctx, "minRadius");
                                                            for(ServerPlayer target : targets){
                                                                boolean canPlace = placeHead(target, name, maxRadius, minRadius);
                                                                if(canPlace)
                                                                    ctx.getSource().sendSuccess(() -> Component.literal("Placed a head near player " + target.getName().getString()), true);
                                                                else
                                                                    ctx.getSource().sendSuccess(() -> Component.literal("Couldn't place head near player " + target.getName().getString()), true);
                                                            }
                                                            return 1;
                                                        }))))));

        dispatcher.register(
                literal("playScarySound")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("targets", EntityArgument.players()).
                                then(Commands.argument("radius", IntegerArgumentType.integer(0))
                                        .executes(ctx -> {
                                            Collection<ServerPlayer> targets = EntityArgument.getPlayers(ctx, "targets");
                                            int radius = IntegerArgumentType.getInteger(ctx, "radius");
                                            for(ServerPlayer target : targets){
                                                boolean didPlay = playScarySound(target, radius);
                                                if(didPlay)
                                                    ctx.getSource().sendSuccess(() -> Component.literal("Played a scary sound near player " + target.getName().getString()), true);
                                                else
                                                    ctx.getSource().sendSuccess(() -> Component.literal("Couldn't play a scary sound because the scary_sound_list config is empty"), true);
                                            }
                                            return 1;
                                        }))));

        dispatcher.register(
                literal("resetMessages")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .executes(ctx -> {
                            SavedDataStorage storage = (ctx.getSource().getServer()).overworld().getDataStorage();
                            SavedDataHorror savedData = storage.computeIfAbsent(SavedDataHorror.TYPE);
                            savedData.setPlayerMessages(new ArrayList<>());
                            ctx.getSource().sendSuccess(() -> Component.literal("Successfully reset all messages"), true);
                            return 1;
                        }));
    }
}
