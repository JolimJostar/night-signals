package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractBedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.RotationSegment;
import net.minecraft.world.level.chunk.ChunkAccess;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static net.minecraft.world.level.block.state.properties.BlockStateProperties.*;

/** The generator builds only an empty hall. All reads of live player data run on the server thread. */
final class BedRoom {
    private static final int[] CENTERS = {6, 18, 29, 41};
    private final Set<UUID> visitors = new HashSet<>();
    private final Set<BlockPos> beds = new HashSet<>();
    private final Set<BlockPos> used = new HashSet<>();
    private boolean guided;

    // Leave a walkable perimeter around each raised 9x9 copy, even for a solid house.
    static void generate(ChunkAccess chunk, int x0, int z0) {
        var pos = new BlockPos.MutableBlockPos();
        for (int x=x0; x<x0+16; x++) for (int z=z0; z<z0+16; z++) {
            int u = x-48;
            boolean wall = wall(u,z);
            var inner = (wall ? Blocks.STRIPPED_BAMBOO_BLOCK : Blocks.AIR).defaultBlockState();
            var birch = Blocks.STRIPPED_BIRCH_WOOD.defaultBlockState()
                    .setValue(AXIS, (u+z)%2==0 ? Direction.Axis.Z : Direction.Axis.X);
            chunk.setBlockState(pos.set(x,1,z), birch);
            // The neighboring templates end at Y=6. Cap the doorways at their ceiling.
            boolean door = !wall && (u==0 || u==47 || z==0 || z==47);
            for (int y=2; y<=7; y++) chunk.setBlockState(pos.set(x,y,z), door && y>=6 ? birch : inner);
            chunk.setBlockState(pos.set(x,8,z), x%4==2 && z%4==2
                    ? Blocks.REDSTONE_LAMP.defaultBlockState().setValue(LIT,true) : birch);
        }
    }

    static boolean reserved(int x,int z) {
        for (int a : CENTERS) for (int b : CENTERS)
            if (Math.abs(x-a)<=4 && Math.abs(z-b)<=4) return true;
        return false;
    }

    static boolean wall(int u,int z) {
        return ((u==0 || u==47) && !opening(z)) || ((z==0 || z==47) && !opening(u))
                || (u==12 || u==23 || u==35) && z%12>=3 && z%12<=8
                || (z==12 || z==23 || z==35) && u%12>=3 && u%12<=8;
    }

    private static boolean opening(int n) { return n>=7 && n<=10 || n>=37 && n<=40; }

    private static void guide(BackroomsVisit.MazeLevel lobby) {
        var notes = notes();
        int[] xs = {20,22,23,25,26,28,30};
        var state = Blocks.OAK_SIGN.defaultBlockState().setValue(StandingSignBlock.ROTATION,
                RotationSegment.convertToSegment(Direction.NORTH));
        for (int i=0; i<notes.length; i++) {
            var pos = new BlockPos(xs[i],2,28);
            if (!lobby.isEmptyBlock(pos) || !state.canSurvive(lobby,pos) || TravelSafety.occupied(lobby,pos,pos)
                    || !lobby.setBlock(pos,state,Placement.FLAGS)
                    || !(lobby.getBlockEntity(pos) instanceof SignBlockEntity sign)) continue;
            // Reverse the six main boards when facing south. The torch hint stands alone.
            sign.setText(note(notes[i==notes.length-1 ? i : notes.length-2-i]), SignTextSlot.FRONT);
            sign.setText(note(notes[i]), SignTextSlot.BACK);
            sign.setWaxed(true);
        }
    }

    // Adjacent pairs carry the two longer messages. Each face reads left to right.
    static String[] notes() {
        return new String[]{
            Text.pick("Hi. I hope I\ncan help someone\nbefore I get\nout myself.", "Привет, надеюсь\nсмогу помочь\nкому-то перед\nтем выйду сам"),
            Text.pick("There's no use\nbreaking or\nbuilding things\nhere.", "\nСтроить базу\nбесполезно,\n"),
            Text.pick("The maze\nchanges\nevery time.\n", "\nлабиринт каждый\nраз меняется\n"),
            Text.pick("\nI followed\nthe signs\n", "\nЯ следовал за\nтабличками и\n"),
            Text.pick("and found\nsomething like\na portal.\n", "нашел что-то\nтипо вроде\nпортала\n"),
            Text.pick("Don't stay in\none place too\nlong. God be\nwith you.", "Не задерживайся\nна одном месте,\nбог в помощь\n"),
            Text.pick("Follow the\ntorches. I left\nthem along\nthe way.", "Если увидишь\nфакел, иди туда.\nЯ оставлял их\nпо пути.")
        };
    }

    private static SignText note(String note) {
        var lines = List.of(note.split("\n",-1)).stream().<Component>map(Component::literal).toList();
        return new SignText(lines,lines,DyeColor.BLACK,false);
    }

    void prepare(BackroomsVisit.MazeLevel lobby, ServerPlayer player) {
        if (!guided) {
            guided = true;
            guide(lobby);
        }
        var settings = Settings.current();
        if (!settings.privacy.rememberLocations() || !settings.capabilities.worldEdits()
                || visitors.contains(player.getUUID())) return;
        var spawn = player.getRespawnConfig();
        if (spawn == null || spawn.forced() || spawn.respawnData().dimension()!=Level.OVERWORLD) return;
        var world = lobby.getServer().overworld();
        var center = spawn.respawnData().pos();
        if (beds.contains(center)) return;
        for (int x : new int[]{-4,4}) for (int z : new int[]{-4,4}) {
            var corner = center.offset(x,0,z);
            if (!world.isInWorldBounds(corner) || !world.getWorldBorder().isWithinBounds(corner)) return;
        }
        var bed = world.getBlockState(center);
        if (!(bed.getBlock() instanceof AbstractBedBlock)) return;
        var facing = bed.getValue(HORIZONTAL_FACING);
        var other = center.relative(bed.getValue(BED_PART)==BedPart.HEAD ? facing.getOpposite() : facing);
        var half = world.getBlockState(other);
        if (!half.is(bed.getBlock()) || half.getValue(HORIZONTAL_FACING)!=facing
                || half.getValue(BED_PART)==bed.getValue(BED_PART)) return;
        // Finish any synchronous source chunk loads before checking the destination for edits.
        for (int dx : new int[]{-4,4}) for (int dz : new int[]{-4,4})
            world.getChunkAt(center.offset(dx,0,dz));
        var slot = freeSlot(lobby);
        if (slot == null) return;
        used.add(slot);
        beds.add(center);
        beds.add(other);
        visitors.add(player.getUUID());
        for (var from : BlockPos.betweenClosed(center.offset(-4,-1,-4),center.offset(4,3,4))) {
            var block = world.getBlockState(from);
            if (from.equals(center) || from.equals(other)) block = block.setValue(OCCUPIED,false);
            else if (!decorative(block)) {
                if (from.getY()!=center.getY()-1) continue;
                block = Blocks.BIRCH_PLANKS.defaultBlockState();
            }
            lobby.setBlock(slot.offset(from.subtract(center)),block,Placement.FLAGS);
        }
    }

    private BlockPos freeSlot(BackroomsVisit.MazeLevel lobby) {
        for (int z : CENTERS) for (int x : CENTERS) {
            var slot = new BlockPos(48+x,3,z);
            if (used.contains(slot)) continue;
            var low = slot.offset(-4,-1,-4);
            var high = slot.offset(4,3,4);
            if (!TravelSafety.occupied(lobby,low,high)
                    && BlockPos.betweenClosedStream(low,high).allMatch(lobby::isEmptyBlock)
                    && BlockPos.betweenClosedStream(low.below(),low.offset(8,-1,8)).allMatch(p ->
                    lobby.getBlockState(p).isFaceSturdy(lobby,p,Direction.UP))) return slot;
        }
        return null;
    }

    private static final Pattern DECOR = Pattern.compile(
            "stone|dirt|grass_block|cobblestone|bricks|bookshelf|obsidian|glass|glass_pane|terracotta|"
            + ".*_(planks|log|wood|stairs|slab|fence|wall|wool|carpet|glass|glass_pane|terracotta|"
            + "concrete|bricks|tiles|sandstone|quartz|quartz_block|stone|cobblestone)");

    static boolean decorative(BlockState state) {
        if (state.isAir() || state.hasBlockEntity() || !state.getFluidState().isEmpty()) return false;
        var id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return id.getNamespace().equals("minecraft") && !id.getPath().startsWith("infested_")
                && DECOR.matcher(id.getPath()).matches();
    }
}
