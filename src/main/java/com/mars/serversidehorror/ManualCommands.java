package com.mars.serversidehorror;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.phys.Vec3;

import java.util.*;

import static com.mars.serversidehorror.CommonClass.*;
import static com.mars.serversidehorror.ServersideHorrorConfig.*;
import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/** Self-targeted tests. Natural chances and grace never gate these commands. */
public final class ManualCommands {
    private static final String HELP = """
            Night Signals · /horror <event>
            Watchers: watcher, starer, copy, join [name], visitor
            Sound & vision: steps, mining, sound, jumpscare, night
            Jumpscare: shuffle 1, 3, 4, 6, 7 by default. Use jumpscare 1-8 to pick a design.
            World edits: sign, head, myhead, torches, redstone, leaves
            Hazards: trap [1-4], lightning, fire, dungeon, bedrock
            Controls: back, stop (clears active effects, keeps block edits)""";
    private static final List<String> EVENTS = List.of("watcher","starer","copy","join","visitor",
            "steps","mining","sound","jumpscare","night","sign","head","myhead",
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
        root.then(literal("stop").executes(c -> stop(c.getSource())));
        for (String event : EVENTS) {
            var child = literal(event).executes(c -> trigger(c.getSource().getPlayerOrException(), event, null));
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
            if (event.equals("join") || event.equals("starer") || event.equals("head")) {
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

    private static int stop(CommandSourceStack source) {
        MinecraftServer server = source.getServer();
        for (ServerPlayer fake : FAKE_PLAYERS.keySet()) {
            removeFakePlayer(server,fake);
        }
        FAKE_JOINERS.keySet().forEach(f -> fakeJoinerLeave(server,f));
        FAKE_JOINERS.clear();
        FAKE_PLAYERS.clear();
        FAKE_JOINERS_TALKERS.clear();
        TO_BE_HIT_BY_LIGHTNING.clear();
        Jumpscares.stop();
        TO_BE_JUMP_SCARED.clear();
        TORCHES_TO_BE_BROKEN.clear();
        TORCHES_TO_BE_REPLACED.clear();
        BLOCKS_TO_BE_MINED_FAKE.clear();
        Footsteps.stop();
        NightClock.release(server.overworld());
        source.sendSystemMessage(Component.literal("Cleared active scares and queues. World edits and automatic events remain."));
        return 1;
    }

    private static int message(ServerPlayer p, String text, boolean success) {
        p.sendSystemMessage(Component.literal((success ? "§a" : "§e") + text));
        return success ? 1 : 0;
    }

    private static String pick(List<String> names, String fallback) {
        return names.isEmpty() ? fallback : names.get(safeRandomRange(names.size()));
    }

    private static int trigger(ServerPlayer p, String event, String name) {
        if (name != null && !name.matches("[A-Za-z0-9_]{1,16}"))
            return message(p,"Use a 1–16 character player name.",false);
        MinecraftServer server = p.level().getServer();
        ServerLevel level = p.level();
        switch (event) {
            case "jumpscare" -> particleJumpScare(p);
            case "sound" -> {
                if (!playScarySound(p, 5)) return message(p,"Add a sound to scary_sound_list first.",false);
            }
            case "steps" -> {
                if (Footsteps.busy(p)) return message(p,"A footstep sequence is already in progress.",false);
                if (!Footsteps.start(p,true)) return message(p,"Stand near solid ground and try again.",false);
            }
            case "mining" -> {
                Direction behind = p.getDirection().getOpposite();
                var queue = BLOCKS_TO_BE_MINED_FAKE;
                for (int n=7; n>=1; --n) {
                    BlockPos pos = p.getOnPos().relative(behind,n).below(2);
                    if (level.isEmptyBlock(pos)) pos = p.getOnPos();
                    if (!level.isEmptyBlock(pos)) queue.put(pos,p);
                }
                if (queue.isEmpty()) return message(p,"Stand on solid ground and try again.",false);
                // The queue is keyed by position. Ensure the sound is heard even on a tiny ledge.
                if (queue.size()==1) {
                    var sound = level.getBlockState(p.getOnPos()).getSoundType();
                    level.playSound(null,p.getOnPos(),sound.getBreakSound(),
                            net.minecraft.sounds.SoundSource.BLOCKS,1,1);
                }
            }
            case "watcher", "starer", "copy" -> {
                String id = switch(event) {
                    case "watcher" -> "MarsThePlanet_";
                    case "copy" -> p.getScoreboardName();
                    default -> name != null ? name : pick(starer_list,"Visitor");
                };
                int before = FAKE_PLAYERS.size();
                spawnFakePlayer(p,id,14,event.equals("watcher"),true);
                if (FAKE_PLAYERS.size()==before) return message(p,"No visible spawn point. Try an open area.",false);
            }
            case "join", "visitor" -> {
                boolean ok;
                if (event.equals("join")) {
                    List<String> seen = getSeenPlayers(server);
                    seen.removeAll(Arrays.asList(server.getPlayerList().getPlayerNamesArray()));
                    ok = addFakeJoiner(server,name != null ? name : pick(seen,p.getScoreboardName()),true);
                } else {
                    String[] parts = pick(random_fake_joiner_list, "Visitor;Hello?").split(";");
                    if (parts.length<2) return message(p,"Visitor needs a name and a message in the config.",false);
                    ok = addFakeJoiner(server,parts[0],parts[safeRandomRange(1,parts.length)],60);

                }
                if (!ok) return message(p,"Could not create a visitor.",false);
            }
            case "night" -> {
                if (level != server.overworld()) return message(p,"Run this in the Overworld.",false);
                if (!NightClock.freeze(level)) return message(p,"Daylight cycle was already off.",false);
                return message(p,"Midnight frozen. Use /horror stop to resume time.",true);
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
                var queue = event.equals("torches") ? TORCHES_TO_BE_BROKEN : TORCHES_TO_BE_REPLACED;
                int count = 0;
                for (BlockPos pos : BlockPos.betweenClosed(p.blockPosition().offset(-10,-6,-10), p.blockPosition().offset(10,6,10))) {
                    var b = level.getBlockState(pos);
                    if (b.is(Blocks.TORCH) || b.is(Blocks.WALL_TORCH)) {
                        queue.put(pos.immutable(),p);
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
