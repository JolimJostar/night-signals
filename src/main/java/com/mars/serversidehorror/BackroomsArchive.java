package com.mars.serversidehorror;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.*;

/** Bounded, per-save Overworld observations. No chunk loads or live world references. */
public final class BackroomsArchive extends SavedData {
    private static final int MAX_BLOCKS = 8192, MAX_SIGNS = 512;
    private final LinkedHashMap<BlockPos, Placement> blocks = new LinkedHashMap<>();
    private final LinkedHashSet<Writing> signs = new LinkedHashSet<>();

    private record Placement(UUID author, BlockPos pos, BlockState state) {
        static final Codec<Placement> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.STRING_CODEC.fieldOf("author").forGetter(Placement::author),
                BlockPos.CODEC.fieldOf("pos").forGetter(Placement::pos),
                BlockState.CODEC.fieldOf("block").forGetter(Placement::state)
        ).apply(i,Placement::new));
    }

    private record Writing(UUID author, LobbyFragments.Message message) {
        private static final Codec<List<String>> LINES = Codec.STRING.listOf(4,4);
        static final Codec<Writing> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.STRING_CODEC.fieldOf("author").forGetter(Writing::author),
                LINES.fieldOf("lines").forGetter(w -> w.message.lines()),
                LINES.fieldOf("filtered").forGetter(w -> w.message.filtered())
        ).apply(i,(id,lines,filtered) -> new Writing(id,new LobbyFragments.Message(lines,filtered))));
    }

    static final SavedDataType<BackroomsArchive> TYPE = ModSavedData.type("backrooms_archive",
            () -> new BackroomsArchive(List.of(),List.of()), RecordCodecBuilder.create(i -> i.group(
                    Placement.CODEC.listOf(0,MAX_BLOCKS).fieldOf("blocks").forGetter(a -> List.copyOf(a.blocks.values())),
                    Writing.CODEC.listOf(0,MAX_SIGNS).fieldOf("signs").forGetter(a -> List.copyOf(a.signs))
            ).apply(i,BackroomsArchive::new)));

    private BackroomsArchive(List<Placement> saved, List<Writing> messages) {
        for (var p : saved) if (BedRoom.decorative(p.state)) blocks.put(p.pos,p);
        signs.addAll(messages);
    }

    private static BackroomsArchive archive(ServerLevel world) {
        if (world.dimension()!=Level.OVERWORLD || !world.getServer().isSameThread()) return null;
        var owner = BackroomsVisit.of(world.getServer());
        return owner == null ? null : owner.archive;
    }

    private static boolean enabled() {
        var settings = Settings.current();
        return settings.enabled && settings.capabilities.worldEdits() && settings.capabilities.travel()
                && settings.family(EventId.Family.TRAVEL) && settings.rule(EventId.BACKROOMS).enabled();
    }

    public static void placed(ServerPlayer player, BlockPos pos) {
        var world = player.level();
        var data = archive(world);
        if (data==null || !enabled() || !Settings.current().privacy.rememberLocations()) return;
        var state = world.getBlockState(pos);
        if (!BedRoom.decorative(state)) return;
        var key = pos.immutable();
        data.blocks.putLast(key,new Placement(player.getUUID(),key,state));
        if (data.blocks.size()>MAX_BLOCKS) data.blocks.pollFirstEntry();
        data.setDirty();
    }

    // Removing a block invalidates its attribution. Shape changes can keep the original author.
    public static void changed(ServerLevel world, BlockPos pos, BlockState state) {
        var data = archive(world);
        if (data==null) return;
        var old = data.blocks.get(pos);
        if (old==null || old.state==state) return;
        if (state.is(old.state.getBlock()) && BedRoom.decorative(state))
            data.blocks.put(old.pos,new Placement(old.author,old.pos,state));
        else data.blocks.remove(pos);
        data.setDirty();
    }

    public static void edited(ServerPlayer author, SignText before, SignText after) {
        var data = archive(author.level());
        if (data==null || !enabled() || !Settings.current().privacy.recordSigns() || before==after) return;
        var lines = after.getMessages(false).stream().map(Component::getString).toList();
        if (lines.stream().allMatch(String::isBlank)
                || lines.equals(before.getMessages(false).stream().map(Component::getString).toList())) return;
        var filtered = after.getMessages(true).stream().map(Component::getString).toList();
        data.signs.addLast(new Writing(author.getUUID(),new LobbyFragments.Message(lines,filtered)));
        if (data.signs.size()>MAX_SIGNS) data.signs.removeFirst();
        data.setDirty();
    }

    LobbyFragments draw(UUID opener, long seed, LobbyFragments last) {
        if (opener==null || !enabled()) return LobbyFragments.EMPTY;
        var privacy = Settings.current().privacy;
        var random = new Random(seed);
        var pieces = privacy.rememberLocations() ? fragments(opener) : List.<LobbyFragments.Piece>of();
        var messages = privacy.recordSigns() ? signs.stream().filter(w -> !w.author.equals(opener))
                .map(Writing::message).distinct().toList() : List.<LobbyFragments.Message>of();
        return new LobbyFragments(sample(pieces,last.pieces(),random),sample(messages,last.messages(),random));
    }

    // Draw at most half of each pool, preferring content absent from the preceding visit.
    private static <T> List<T> sample(List<T> pool, List<T> previous, Random random) {
        if (pool.size()<2) return List.copyOf(pool);
        var choices = new ArrayList<>(pool);
        choices.removeAll(previous);
        if (choices.isEmpty()) choices.addAll(pool);
        Collections.shuffle(choices,random);
        return List.copyOf(choices.subList(0,Math.min(Math.min(16,pool.size()/2),choices.size())));
    }

    // Follow face-connected placements by the same player. Keep each slice within 5 x 4 x 5.
    private List<LobbyFragments.Piece> fragments(UUID opener) {
        var remaining = new LinkedHashMap<>(blocks);
        var choices = new LinkedHashSet<LobbyFragments.Piece>();
        while (!remaining.isEmpty()) {
            var first = remaining.pollFirstEntry().getValue();
            if (first.author.equals(opener)) continue;
            var group = new ArrayList<Placement>();
            group.add(first);
            int x = first.pos.getX(), y = first.pos.getY(), z = first.pos.getZ();
            int maxX=x, maxY=y, maxZ=z;
            for (int i=0; i<group.size(); i++) for (var direction : Direction.values()) {
                var pos = group.get(i).pos.relative(direction);
                var next = remaining.get(pos);
                if (next==null || !next.author.equals(first.author)) continue;
                int nx=pos.getX(), ny=pos.getY(), nz=pos.getZ();
                if (nx<maxX-4 || nx>x+4 || ny<maxY-3 || ny>y+3 || nz<maxZ-4 || nz>z+4) continue;
                x=Math.min(x,nx); y=Math.min(y,ny); z=Math.min(z,nz);
                maxX=Math.max(maxX,nx); maxY=Math.max(maxY,ny); maxZ=Math.max(maxZ,nz);
                group.add(remaining.remove(pos));
            }
            if (group.size()<2) continue;
            var origin = new BlockPos(x,y,z);
            var cells = new HashMap<BlockPos,BlockState>();
            for (var p : group) cells.put(p.pos.subtract(origin),p.state);
            choices.add(new LobbyFragments.Piece(maxX-x+1,maxZ-z+1,Map.copyOf(cells)));
        }
        return List.copyOf(choices);
    }
}
