package com.mars.serversidehorror;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.Team;

import java.util.*;
import java.util.function.Consumer;

import static com.mars.serversidehorror.CommonClass.*;
import static com.mars.serversidehorror.ServersideHorrorConfig.*;

/** Transient events belong to one connected player in one dimension. Server thread only. */
public final class PlayerEvents {
    private static final Map<ServerPlayer, PlayerEvents> sessions = new IdentityHashMap<>();
    private final ServerPlayer owner;
    private final ServerLevel level;
    public final BlockQueue breaking = new BlockQueue(), replacing = new BlockQueue();
    public final PhantomMining mining;
    public boolean lightning;
    final CosmeticLightning bolts = new CosmeticLightning();
    final MimicSteps mimic;
    final WatcherDoors doors;
    final Hauntings haunts;
    final StuckDoor stuck;
    public final Escalation events;
    private final Map<ServerPlayer, Watcher> watchers = new HashMap<>();
    final Watcher.Search watcherSearch=new Watcher.Search();
    private WatcherRequest pendingWatcher;
    private int watcherCheck;
    private final Map<ServerPlayer, Visitor> visitors = new HashMap<>();

    private PlayerEvents(ServerPlayer player) {
        owner = player;
        mining = new PhantomMining(player);
        mimic = new MimicSteps(player);
        doors = new WatcherDoors(player);
        haunts = new Hauntings(player,this);
        stuck = new StuckDoor(player);
        events = new Escalation(player,this);
        level = player.level();
    }

    public static PlayerEvents of(ServerPlayer player) {
        var old = sessions.get(player);
        if (old != null && old.level != player.level()) stop(player);
        return sessions.computeIfAbsent(player, PlayerEvents::new);
    }

    public static void tick() {
        for (var player : List.copyOf(sessions.keySet())) {
            var events = sessions.get(player);
            if (events == null) continue;
            if (!player.isAlive() || player.hasDisconnected() || player.level() != events.level) stop(player);
            else events.advance();
        }
    }

    public static void stop(ServerPlayer player) {
        var events = sessions.remove(player);
        if (events != null && player.connection != null && !player.hasDisconnected()) {
            events.mining.clearTorch();
            events.doors.clear();
            events.haunts.clear();
            events.bolts.clear(player);
            events.stuck.cancel();
            events.watchers.forEach(events::removeWatcher);
            events.visitors.keySet().forEach(events::leave);
        }
        Footsteps.stop(player);
        Jumpscares.stop(player);
    }

    public static void stopAll() {
        for (var player : List.copyOf(sessions.keySet())) stop(player);
        Footsteps.stop();
        Jumpscares.stop();
    }

    public static void reset() {
        sessions.clear();
        Footsteps.stop();
        Jumpscares.reset();
        ManualCommands.reset();
    }

    public static void sound(ServerPlayer player, BlockPos pos, SoundEvent sound, SoundSource channel,
                             float volume, float pitch) {
        sound(player, pos.getX()+0.5, pos.getY()+0.5, pos.getZ()+0.5, sound, channel, volume, pitch);
    }

    public static void sound(ServerPlayer player, double x, double y, double z, SoundEvent sound,
                             SoundSource channel, float volume, float pitch) {
        player.connection.send(new ClientboundSoundPacket(BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound),
                channel, x, y, z, volume, pitch, random.nextLong()));
    }

    public static final class BlockQueue {
        private final LinkedHashSet<BlockPos> positions = new LinkedHashSet<>();
        private int cooldown;
        public void add(BlockPos pos) { positions.add(pos.immutable()); }
        public int size() { return positions.size(); }

        private void tick(Consumer<BlockPos> action) {
            if (cooldown > 0) { cooldown--; return; }
            if (positions.isEmpty()) return;
            action.accept(positions.removeFirst());
            cooldown = 10;
        }
    }

    private void torch(BlockPos pos, boolean replace) {
        if (!level.isLoaded(pos)) return;
        var state = level.getBlockState(pos);
        if (!state.is(Blocks.TORCH) && !state.is(Blocks.WALL_TORCH)) return;
        if (!replace) {
            level.destroyBlock(pos, true);
            return;
        }
        var block = state.is(Blocks.WALL_TORCH) ? Blocks.REDSTONE_WALL_TORCH : Blocks.REDSTONE_TORCH;
        level.setBlock(pos, block.withPropertiesOf(state), 3);
        sound(owner, pos, SoundEvents.WOOD_BREAK, SoundSource.BLOCKS, 1f, 0.8f);
    }

    // Owned by the target session. Manual retries are independent of natural
    // odds, grace and escalation. Only the operator who asked gets feedback.
    private record WatcherRequest(CommandSourceStack source,String name,int radius,boolean hidden,WatcherReveal.Kind requested) {
        void reply(ServerPlayer target,String text,ChatFormatting color) {
            var sender=source.getPlayer();
            String prefix=sender==target ? "" : "["+target.getScoreboardName()+"] ";
            var line=Component.literal(prefix+text).withStyle(color);
            if (sender!=null) sender.sendSystemMessage(line);
            else source.sendSystemMessage(line);
        }
    }

    boolean requestWatcher(CommandSourceStack source,String name,int radius,boolean hidden,WatcherReveal.Kind requested) {
        var request=new WatcherRequest(source,name,radius,hidden,requested);
        if (pendingWatcher!=null) {
            request.reply(owner,"A watcher request is already pending. Checking every 5 seconds.",ChatFormatting.YELLOW);
            return false;
        }
        watcherSearch.reset();
        pendingWatcher=request;
        checkWatcher();
        return true;
    }

    boolean cancelWatcherRequest() {
        if (pendingWatcher==null || pendingWatcher.source.getPlayer()!=owner) return false;
        pendingWatcher=null;
        watcherCheck=0;
        return true;
    }

    private void checkWatcher() {
        var request=pendingWatcher;
        var sender=request.source.getPlayer();
        if (sender!=null && sender.hasDisconnected()) {
            pendingWatcher=null;
            return;
        }
        var result=spawnWatcher(owner,request.name,request.radius,request.hidden,request.requested);
        if (result.spawned()) {
            pendingWatcher=null;
            request.reply(owner,result.message(),ChatFormatting.GREEN);
        } else {
            watcherCheck=5*20;
            String mode=request.requested==null ? "" : " ("+request.requested.command()+")";
            request.reply(owner,"Watcher waiting"+mode+". "+result.message()+" Retrying in 5 seconds.",ChatFormatting.YELLOW);
        }
    }

    void watch(ServerPlayer fake,boolean hide,WatcherReveal.Plan plan) {
        var watcher=watch(fake);
        watcher.reveal=new WatcherReveal(owner,plan);
        watcherSearch.remember(plan,owner.level().getGameTime());
        if (hide) {
            // Send a temporary team only to this viewer. Never edit the server scoreboard.
            var board = new Scoreboard();
            var team = board.addPlayerTeam("ns" + fake.getId());
            team.setNameTagVisibility(Team.Visibility.NEVER);
            board.addPlayerToTeam(fake.getScoreboardName(), team);
            watcher.team = team;
            owner.connection.send(ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(team,true));
        }
    }

    Watcher watch(ServerPlayer fake) {
        var watcher=new Watcher();
        watchers.put(fake,watcher);
        return watcher;
    }

    public int watcherCount() { return watchers.size(); }

    private void removeWatcher(ServerPlayer fake, Watcher watcher) {
        owner.connection.send(new ClientboundRemoveEntitiesPacket(fake.getId()));
        owner.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(fake.getUUID())));
        if (watcher.team != null)
            owner.connection.send(ClientboundSetPlayerTeamPacket.createRemovePacket(watcher.team));
    }

    private static final class Visitor {
        int ticks;
        int delay;
        String message;
    }

    boolean canVisit(String name) {
        if (name==null || name.length()>16 || !name.matches("[.]?[A-Za-z0-9_]+")) return false;
        return level.getServer().getPlayerList().getPlayerByName(name)==null && visitor(name).isEmpty();
    }

    Optional<ServerPlayer> visitor(String name) {
        return visitors.keySet().stream().filter(fake -> fake.getScoreboardName().equalsIgnoreCase(name)).findFirst();
    }

    List<String> offlineNames() {
        var server = level.getServer();
        var names = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        names.addAll(WatcherAppearance.of(server).knownNames());
        names.addAll(getSeenPlayers(server));
        names.removeIf(name -> !canVisit(name));
        return new ArrayList<>(names);
    }

    // A genuine join replaces the private profile without a misleading leave message.
    public static void realJoin(String name) {
        for (var state : sessions.values()) {
            state.visitor(name).ifPresent(fake -> {
                state.visitors.remove(fake);
                state.owner.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(fake.getUUID())));
            });
        }
    }

    void visit(ServerPlayer fake, String message, int delay, int lifetime) {
        var visitor = new Visitor();
        visitor.ticks = lifetime>0 ? lifetime : safeRandomRange(600,60000);
        visitor.message = message;
        visitor.delay = delay > 0 ? delay : safeRandomRange(1,visitor.ticks);
        visitors.put(fake, visitor);
    }

    public Set<ServerPlayer> visitors() { return Collections.unmodifiableSet(visitors.keySet()); }

    public boolean dismiss(ServerPlayer fake) {
        if (visitors.remove(fake) == null) return false;
        leave(fake);
        return true;
    }

    private void leave(ServerPlayer fake) {
        owner.sendSystemMessage(Component.translatable("multiplayer.player.left", fake.getName())
                .withStyle(ChatFormatting.YELLOW));
        owner.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(fake.getUUID())));
    }

    public boolean rollVisitors() {
        int before = visitors.size();
        if (fake_joiner_enable && chanceOneIn(fake_joiner_chance)) {
            var names = offlineNames();
            if (!names.isEmpty()) addFakeJoiner(owner, names.get(safeRandomRange(names.size())), true);
        }
        if (visitors.size()==before && random_fake_joiner_enable && !random_fake_joiner_list.isEmpty() && chanceOneIn(random_fake_joiner_chance)) {
            var words = random_fake_joiner_list.get(safeRandomRange(random_fake_joiner_list.size())).split(";");
            if (words.length > 1) addFakeJoiner(owner, words[0], words[safeRandomRange(1,words.length)], 0);
        }
        return visitors.size() > before;
    }

    public static void doorTarget(ServerPlayer player,int id,boolean attack) {
        var session=sessions.get(player);
        if (session!=null && session.level==player.level()) session.stuck.interact(session,id,attack);
    }

    static boolean heldByOther(ServerPlayer player,BlockPos pos) {
        for (var session : sessions.values()) {
            if (session.owner!=player && session.level==player.level() && session.stuck.holds(pos)) return true;
        }
        return false;
    }

    public static boolean blockDoor(ServerPlayer player,BlockPos pos,BlockState state) {
        if (state.getValue(DoorBlock.OPEN) || !((DoorBlock)state.getBlock()).type().canOpenByHand()) return false;
        var lower=state.getValue(DoorBlock.HALF)==DoubleBlockHalf.LOWER ? pos : pos.below();
        // Give a second player a normal opening even with the chance forced to 100%.
        for (var session : sessions.values()) {
            if (session.owner!=player && session.level==player.level() && session.stuck.holds(lower)) {
                session.stuck.cancel();
                return false;
            }
        }
        var session=of(player);
        return session.stuck.use(session,lower);
    }

    public static void doorChanged(ServerLevel level,BlockPos pos) {
        for (var session : sessions.values())
            if (session.level==level) session.haunts.changed(pos);
    }

    public static void closedDoor(ServerPlayer player,BlockPos pos) {
        if (haunted_doors_enable && player.level().isLoaded(pos)
                && player.level().getBlockState(pos).getBlock() instanceof DoorBlock)
            of(player).haunts.remember(pos,false);
    }

    public static void stepped(ServerPlayer player) {
        var state = sessions.get(player);
        if (state != null && state.level == player.level()) state.mimic.stepped();
    }

    public static void dugAt(ServerPlayer player, BlockPos pos) {
        var events = sessions.get(player);
        if (events != null) events.mining.dugAt(pos);
    }

    private void advance() {
        if (pendingWatcher!=null && --watcherCheck==0) checkWatcher();
        breaking.tick(pos -> torch(pos, false));
        replacing.tick(pos -> torch(pos, true));
        mining.tick();
        mimic.tick();
        stuck.tick(this);
        doors.tick();
        haunts.tick();
        bolts.tick(owner);
        watchers.entrySet().removeIf(entry -> {
            var watcher = entry.getValue();
            if (!watcher.expired(owner,entry.getKey())) return false;
            removeWatcher(entry.getKey(),watcher);
            return true;
        });
        visitors.entrySet().removeIf(entry -> {
            var visitor = entry.getValue();
            if (--visitor.ticks <= 0) {
                leave(entry.getKey());
                return true;
            }
            if (visitor.message != null && --visitor.delay == 0) {
                owner.connection.send(new ClientboundDisguisedChatPacket(Component.literal(visitor.message),
                        ChatType.bind(ChatType.CHAT, entry.getKey())));
                visitor.message = null;
            }
            return false;
        });
    }
}
