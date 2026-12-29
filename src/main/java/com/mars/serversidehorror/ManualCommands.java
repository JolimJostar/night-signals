package com.mars.serversidehorror;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.phys.Vec3;

import java.util.*;

import static com.mars.serversidehorror.CommandRegistry.withReveals;
import static com.mars.serversidehorror.CommonClass.*;
import static com.mars.serversidehorror.ServersideHorrorConfig.*;
import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/** Self-targeted tests. Natural chances and grace never gate these commands. */
public final class ManualCommands {
    private static final String HELP = """
            Night Signals · /horror <event>
            Watchers: watcher [step|pass|peek|random|cancel] (retries every 5s)
            One attempt: starer [name [mode]], copy [mode]
            Hauntings: chest (private lid), reopen (real door)
            TAB: join [name] [seconds], leave <name>, visitor
            Sound & vision: door, steps, mimic, escalation, mining, sound [splash], jumpscare, lightning, night
            Jumpscare: shuffle 1, 3, 4, 6, 7 by default. Use jumpscare 1-8 to pick a design.
            World edits: sign, head, myhead, torches, redstone, leaves
            Hazards: trap [1-4], fire, dungeon, bedrock
            Backrooms: backrooms [0-5|boiler], next (level), room (same level), leave (return), spawn (emergency exit)
            Controls: back, stop (personal), stop all (server-wide)""";
    private static final List<String> EVENTS = List.of("chest","reopen","join","visitor",
            "door","steps","mimic","escalation","mining","sound","jumpscare","night","sign","head","myhead",
            "torches","redstone","leaves","trap","lightning","fire","dungeon","bedrock","back");
    private static final Map<UUID, Vec3> returnPositions = new HashMap<>();

    public static void reset() { returnPositions.clear(); }

    private static boolean canUse(CommandSourceStack source) {
        if (Commands.hasPermission(Commands.LEVEL_GAMEMASTERS).test(source)) return true;
        MinecraftServer server = source.getServer();
        ServerPlayer player = source.getPlayer();
        if (player == null || server == null || server.isDedicatedServer()) return false;
        var owner = server.getSingleplayerProfile();
        return owner != null && owner.id().equals(player.getUUID());
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var root = literal("horror").requires(ManualCommands::canUse)
                .executes(c -> help(c.getSource()));
        root.then(literal("help").executes(c -> help(c.getSource())));
        root.then(Backrooms.command());
        root.then(literal("stop").executes(c -> stop(c.getSource(), c.getSource().getPlayer() == null))
                .then(literal("all").executes(c -> stop(c.getSource(), true))));
        root.then(literal("leave").then(argument("name",StringArgumentType.word())
                .executes(c -> leave(c.getSource().getPlayerOrException(),StringArgumentType.getString(c,"name")))));
        root.then(withReveals(literal("watcher"),(c,mode) -> {
            var p=c.getSource().getPlayerOrException();
            return PlayerEvents.of(p).requestWatcher(p.createCommandSourceStack(),null,Watcher.SPAWN_RADIUS,true,mode) ? 1 : 0;
        }).then(literal("cancel").executes(c -> {
            var p=c.getSource().getPlayerOrException();
            boolean cancelled=PlayerEvents.of(p).cancelWatcherRequest();
            return message(p,cancelled ? "Pending watcher request cancelled." : "You have no pending watcher request.",cancelled);
        })));
        root.then(withReveals(literal("copy"),(c,mode) -> {
            var p=c.getSource().getPlayerOrException();
            return starer(p,p.getScoreboardName(),mode);
        }));
        // Keep the first argument a name, including players named "step" or "peek".
        root.then(literal("starer").executes(c -> starer(c.getSource().getPlayerOrException(),null,null))
                .then(withReveals(argument("name",StringArgumentType.word()),(c,mode) ->
                        namedStarer(c.getSource().getPlayerOrException(),StringArgumentType.getString(c,"name"),mode))));
        for (String event : EVENTS) {
            var child = literal(event).executes(c -> trigger(c.getSource().getPlayerOrException(), event, null));
            if (event.equals("sound")) {
                child.then(literal("splash").executes(c -> trigger(c.getSource().getPlayerOrException(),event,null)));
            }
            if (event.equals("jumpscare")) {
                child.then(argument("design", IntegerArgumentType.integer(1, Jumpscares.count()))
                        .executes(c -> Jumpscares.show(c.getSource().getPlayerOrException(), IntegerArgumentType.getInteger(c, "design"))));
                child.then(literal("pool").then(argument("designs", StringArgumentType.greedyString())
                        .executes(c -> Jumpscares.setPool(c.getSource().getPlayerOrException(), StringArgumentType.getString(c, "designs")))));
            }
            if (event.equals("trap")) {
                child.then(argument("number", IntegerArgumentType.integer(1,4))
                        .executes(c -> trap(c.getSource().getPlayerOrException(), IntegerArgumentType.getInteger(c,"number"))));
            }
            if (event.equals("join")) {
                child.then(argument("name",StringArgumentType.word())
                        .executes(c -> join(c.getSource().getPlayerOrException(),StringArgumentType.getString(c,"name"),0))
                        .then(argument("seconds",IntegerArgumentType.integer(1,3600))
                                .executes(c -> join(c.getSource().getPlayerOrException(),
                                        StringArgumentType.getString(c,"name"),IntegerArgumentType.getInteger(c,"seconds")))));
            }
            if (event.equals("head")) {
                child.then(argument("name", StringArgumentType.word())
                        .executes(c -> trigger(c.getSource().getPlayerOrException(), event, StringArgumentType.getString(c,"name"))));
            }
            root.then(child);
        }
        dispatcher.register(root);
    }

    private static int help(CommandSourceStack s) {
        s.sendSystemMessage(Component.literal(HELP));
        return 1;
    }

    private static int stop(CommandSourceStack source, boolean all) {
        if (all) {
            PlayerEvents.stopAll();
            NightClock.release(source.getServer().overworld());
            source.sendSystemMessage(Component.literal("Cleared all active scares and released long night. World edits remain."));
        } else {
            PlayerEvents.stop(source.getPlayer());
            source.sendSystemMessage(Component.literal("Cleared your scares. Use /horror stop all to end a shared long night."));
        }
        return 1;
    }

    private static int message(ServerPlayer p, String text, boolean success) {
        p.sendSystemMessage(Component.literal((success ? "§a" : "§e") + text));
        return success ? 1 : 0;
    }

    private static String pick(List<String> names, String fallback) {
        return names.isEmpty() ? fallback : names.get(safeRandomRange(names.size()));
    }

    private static int join(ServerPlayer p,String name,int seconds) {
        var state = PlayerEvents.of(p);
        if (name==null) {
            var names=state.offlineNames();
            if (names.isEmpty()) {
                for (String entry : random_fake_joiner_list) {
                    String candidate=entry.split(";",2)[0];
                    if (state.canVisit(candidate)) names.add(candidate);
                }
            }
            name=pick(names,"EchoVale");
        }
        // Operator-created visitors only join TAB. No saved or configured chat.
        if (addFakeJoiner(p,name,null,0,seconds*20)) return 1;
        return message(p,"Use an offline name of up to 16 characters that is not already in TAB.",false);
    }

    private static int leave(ServerPlayer p,String name) {
        var state=PlayerEvents.of(p);
        if (state.visitor(name).map(state::dismiss).orElse(false)) return 1;
        return message(p,"No such fake visitor in your TAB list.",false);
    }

    private static BlockHitResult aim(ServerPlayer player,int range) {
        var eye=player.getEyePosition();
        return player.level().clip(new ClipContext(eye,eye.add(player.getLookAngle().scale(range)),
                ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player));
    }

    private static int namedStarer(ServerPlayer p,String name,WatcherReveal.Kind mode) {
        if (!name.matches("[A-Za-z0-9_]{1,16}")) return message(p,"Use a 1–16 character player name.",false);
        return starer(p,name,mode);
    }

    private static int starer(ServerPlayer p,String name,WatcherReveal.Kind mode) {
        if (WatcherAppearance.excluded(name))
            return message(p,"That skin is disabled for watchers and starers.",false);
        var result=spawnWatcher(p,name,Watcher.SPAWN_RADIUS,false,mode);
        return message(p,result.message(),result.spawned());
    }

    private static int trigger(ServerPlayer p, String event, String name) {
        if (name != null && !name.matches("[A-Za-z0-9_]{1,16}"))
            return message(p,"Use a 1–16 character player name.",false);
        MinecraftServer server = p.level().getServer();
        ServerLevel level = p.level();
        switch (event) {
            case "jumpscare" -> particleJumpScare(p);
            case "reopen" -> {
                var hit=aim(p,Hauntings.DOOR_RANGE+1);
                if (hit.getType()!=HitResult.Type.BLOCK
                        || !PlayerEvents.of(p).haunts.remember(hit.getBlockPos(),true))
                    return message(p,"Aim at a closed, unpowered hand-operated door within 24 blocks.",false);
                return message(p,"The real door will open in two seconds if you stay nearby.",true);
            }
            case "chest" -> {
                if (!PlayerEvents.of(p).haunts.startChest(true))
                    return message(p,"Stand with an unused, unblocked chest behind you within six blocks.",false);
                return 1;
            }
            case "sound" -> {
                if (!WaterSplash.play(p))
                    return message(p,"Stand by open water and turn so the water is 4-10 blocks behind you.",false);
            }
            case "door" -> {
                if (!PlayerEvents.of(p).stuck.arm()) return message(p,"A door is already stuck.",false);
                return message(p,"Try opening a closed, unpowered spruce or dark oak door within 30 seconds.",true);
            }
            case "mimic" -> {
                if (!PlayerEvents.of(p).mimic.start()) return message(p,"Footsteps already active.",false);
                return message(p,"Walk or sprint to hear your steps echoed.",true);
            }
            case "escalation" -> {
                if (!PlayerEvents.of(p).events.preview()) return message(p,"Stop active effects first.",false);
                return message(p,"Testing footsteps, then a jumpscare when the view is steady and clear.",true);
            }
            case "steps" -> {
                if (Footsteps.busy(p)) return message(p,"A footstep sequence is already in progress.",false);
                if (!Footsteps.start(p,true)) return message(p,"Stand near solid ground and try again.",false);
            }
            case "mining" -> {
                if (!PlayerEvents.of(p).mining.start(true))
                    return message(p,"Mining is already active or no solid tunnel is nearby.",false);
            }
            case "join" -> { return join(p,null,0); }
            case "visitor" -> {
                String[] parts = pick(random_fake_joiner_list, "Visitor;Hello?").split(";");
                if (parts.length<2) return message(p,"Visitor needs a name and a message in the config.",false);
                if (!addFakeJoiner(p,parts[0],parts[safeRandomRange(1,parts.length)],60))
                    return message(p,"Could not create a visitor.",false);
            }
            case "night" -> {
                if (level != server.overworld()) return message(p,"Run this in the Overworld.",false);
                if (!NightClock.freeze(level)) return message(p,"Daylight cycle was already off.",false);
                return message(p,"Midnight frozen for everyone. Use /horror stop all to resume time.",true);
            }
            case "sign", "head", "myhead" -> {
                if (event.equals("sign") && random_signs_texts.isEmpty()) return message(p,"Sign text list is empty.",false);
                String id = event.equals("myhead") ? p.getScoreboardName() :
                        name != null ? name : pick(heads_from_list_list, p.getScoreboardName());
                var pos = placeManualDecoration(p,event.equals("sign"),id);
                return pos.map(b -> message(p,"Placed at "+b.toShortString(),true))
                        .orElseGet(() -> message(p,"No clear floor nearby.",false));
            }
            case "torches", "redstone" -> {
                var events = PlayerEvents.of(p);
                var queue = event.equals("torches") ? events.breaking : events.replacing;
                int count = 0;
                for (BlockPos pos : BlockPos.betweenClosed(p.blockPosition().offset(-10,-6,-10), p.blockPosition().offset(10,6,10))) {
                    var b = level.getBlockState(pos);
                    if (b.is(Blocks.TORCH) || b.is(Blocks.WALL_TORCH)) {
                        queue.add(pos);
                        if (++count==12) break;
                    }
                }
                return message(p,count==0 ? "Place normal torches within 10 blocks." : "Queued "+count+" torches.",count>0);
            }
            case "leaves" -> {
                int count = removeLeaves(p,12,0);
                return message(p,"Removed "+count+" natural leaf blocks within 12 blocks.",count>0);
            }
            case "lightning" -> {
                if (!hitPlayerLightning(p)) return message(p,"Stand under open sky. No strike queued.",false);
            }
            case "fire" -> {
                if (!startFire(p,8)) return message(p,"No concealed spot beside flammable blocks within 8 blocks.",false);
            }
            case "trap" -> { return trap(p, safeRandomRange(1,5)); }
            case "dungeon", "bedrock", "back" -> {
                if (level != server.overworld()) return message(p,"Run this in the Overworld.",false);
                if (event.equals("back")) {
                    Vec3 old = returnPositions.remove(p.getUUID());
                    if (old == null) return message(p,"No return point in this session.",false);
                    p.connection.teleport(old.x,old.y,old.z,p.getYRot(),p.getXRot());
                    p.fallDistance=0;
                    return 1;
                }
                Vec3 origin = p.position();
                if (event.equals("bedrock")) joinOnBedrock(p,p.connection);
                else if (!joinInDungeon(p,p.connection)) return message(p,"No suitable deepslate volume nearby.",false);
                returnPositions.putIfAbsent(p.getUUID(),origin);
                p.fallDistance=0;
                return message(p,"Use /horror back before leaving the world to return.",true);
            }
            default -> throw new IllegalArgumentException(event);
        }
        return 1;
    }

    private static int trap(ServerPlayer p, int number) {
        var template = p.level().getServer().getStructureTemplateManager().get(Identifier.fromNamespaceAndPath(Constants.MOD_ID,"small_traps/trap_"+number));
        if (template.isEmpty()) return message(p,"Missing trap template.",false);
        var settings = new StructurePlaceSettings().setFinalizeEntities(true).setIgnoreEntities(false);
        var t = template.get();
        var level = p.level();
        var pos = findPlacement(level,p.blockPosition(),t,settings,12,null);
        if (pos.isEmpty() || !t.placeInWorld(level,pos.get(),pos.get(),settings,random,3))
            return message(p,"No suitable flat, clear surface nearby.",false);
        return message(p,"Trap "+number+" placed at "+pos.get().toShortString(),true);
    }
}
