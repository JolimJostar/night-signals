package com.mars.serversidehorror;

import com.mars.serversidehorror.mixin.DisplayAccessor;
import com.mars.serversidehorror.mixin.TextDisplayAccessor;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.network.syncher.SynchedEntityData.DataValue;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Brightness;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** A strip of one-space text backgrounds can be removed in one packet, unlike client-owned dust. */
final class ScareMask {
    private record Strip(double x, double y, int width, int color) {}
    private record Pattern(List<Strip> strips, int width, int height) {}
    private final Pattern full, compact;

    ScareMask(List<Jumpscares.Cell> cells) {
        var layers = cells.stream().sorted(Comparator.comparingDouble(Jumpscares.Cell::z).reversed()).toList();
        full = raster(layers, 1);
        // Bound the number of simultaneous displays translated by a local Geyser bridge.
        Pattern small = full;
        for (int step = 2; small.strips.size() > 192; step++) small = raster(layers, step);
        compact = small;
    }

    private static Pattern raster(List<Jumpscares.Cell> cells, int step) {
        var rows = new TreeMap<Integer, TreeMap<Integer, Integer>>();
        for (var cell : cells) {
            double x = cell.x() / step, y = cell.y() / step;
            double radius = cell.r() * .73 / step;
            int cx = (int)Math.round(x), cy = (int)Math.round(y);
            int reach = (int)Math.ceil(radius);
            for (int j = cy - reach; j <= cy + reach; j++) {
                for (int i = cx - reach; i <= cx + reach; i++) {
                    if (i == cx && j == cy || Math.hypot(x - i, y - j) < radius)
                        rows.computeIfAbsent(j, ignored -> new TreeMap<>()).put(i, cell.c());
                }
            }
        }
        int left = rows.values().stream().mapToInt(TreeMap::firstKey).min().orElseThrow();
        int right = rows.values().stream().mapToInt(TreeMap::lastKey).max().orElseThrow();
        var strips = new ArrayList<Strip>();
        rows.forEach((y, row) -> {
            for (int x = row.firstKey(); x <= row.lastKey();) {
                Integer color = row.get(x++);
                if (color == null) continue;
                int start = x - 1;
                while (color.equals(row.get(x))) x++;
                strips.add(new Strip((start + x - 1 - left - right) * .5,
                        (rows.firstKey() + rows.lastKey()) * .5 - y, x - start, color));
            }
        });
        return new Pattern(List.copyOf(strips), right - left + 1, rows.lastKey() - rows.firstKey() + 1);
    }

    Flash place(ServerPlayer viewer, boolean edge, int side, boolean bedrock) {
        var pattern = bedrock ? compact : full;
        Vec3 eye = viewer.getEyePosition(), look = viewer.getLookAngle().normalize();
        double yaw = Math.toRadians(viewer.getYRot());
        Vec3 right = new Vec3(-Math.cos(yaw), 0, -Math.sin(yaw));
        Vec3 up = right.cross(look).normalize();
        double angle = Math.toRadians(edge ? 42 : 8);
        double range = edge ? 4.2 : 12;
        double unit = Math.min((edge ? 1.05 : 3.2) / pattern.width, (edge ? .72 : 1.85) / pattern.height);
        for (int sign : new int[]{side, -side}) {
            Vec3 offset = look.scale(range * Math.cos(angle)).add(right.scale(sign * range * Math.sin(angle)))
                    .add(up.scale(edge ? 1.22 : .16));
            // A fixed plane faces the initial eye even for steep camera angles.
            double heading = Math.atan2(-offset.x, offset.z);
            var across = new Vec3(-Math.cos(heading), 0, -Math.sin(heading));
            var vertical = across.cross(offset).normalize();
            var flash = new Flash(pattern, eye.add(offset), across.scale(unit), vertical.scale(unit),
                    (float)Math.toDegrees(heading) + 180, (float)Math.toDegrees(Math.asin(offset.normalize().y)),
                    edge ? 2 : 3);
            if (flash.clear(viewer, eye)) return flash;
        }
        return null;
    }

    record Flash(Pattern pattern, Vec3 center, Vec3 right, Vec3 up, float yaw, float pitch, int ticks) {
        private Vec3 point(double x, double y) {
            return center.add(right.scale(x)).add(up.scale(y));
        }

        private boolean clear(ServerPlayer viewer, Vec3 eye) {
            var level = viewer.level();
            // Plane radius is below two blocks. Check the whole ray envelope before clipping.
            int x0 = (int)Math.floor(Math.min(eye.x, center.x) - 2) >> 4;
            int x1 = (int)Math.floor(Math.max(eye.x, center.x) + 2) >> 4;
            int z0 = (int)Math.floor(Math.min(eye.z, center.z) - 2) >> 4;
            int z1 = (int)Math.floor(Math.max(eye.z, center.z) + 2) >> 4;
            for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++)
                if (!level.getChunkSource().hasChunk(x, z)) return false;
            if (blocked(viewer, eye, center)) return false;
            for (var strip : pattern.strips) {
                double half = strip.width * .5;
                for (int i = 0; i <= strip.width; i++) {
                    double x = strip.x - half + i;
                    if (blocked(viewer, eye, point(x, strip.y - .5))
                            || blocked(viewer, eye, point(x, strip.y + .5))) return false;
                }
            }
            return true;
        }

        private static boolean blocked(ServerPlayer viewer, Vec3 eye, Vec3 point) {
            var level = viewer.level();
            return level.isOutsideBuildHeight((int)Math.floor(point.y)) ||
                    level.clip(new ClipContext(eye, point, ClipContext.Block.COLLIDER,
                            ClipContext.Fluid.NONE, viewer)).getType() != HitResult.Type.MISS;
        }

        int[] send(ServerPlayer viewer) {
            int[] ids = new int[pattern.strips.size()];
            var packets = new ArrayList<Packet<? super ClientGamePacketListener>>(ids.length * 2);
            var text = DataValue.create(TextDisplayAccessor.getText(), Component.literal(" "));
            var light = DataValue.create(DisplayAccessor.getBrightness(), new Brightness(11, 11).pack());
            float unit = (float)right.length();
            int index = 0;
            for (var strip : pattern.strips) {
                int id = ids[index++] = viewer.level().getNextEntityId();
                var pos = point(strip.x, strip.y - .5);
                packets.add(new ClientboundAddEntityPacket(id, UUID.randomUUID(), pos.x, pos.y, pos.z,
                        pitch, yaw, EntityTypes.TEXT_DISPLAY, 0, Vec3.ZERO, 0));
                // One space has a 5 by 10 pixel background at 40 pixels/block. Overlap seams slightly.
                var scale = new Vector3f(unit * (strip.width + .008f) * 8, unit * 4.02f, 1);
                packets.add(new ClientboundSetEntityDataPacket(id, List.of(
                        DataValue.create(DisplayAccessor.getScale(), scale), light, text,
                        DataValue.create(TextDisplayAccessor.getBackground(), 0xff000000 | strip.color))));
            }
            viewer.connection.send(new ClientboundBundlePacket(packets));
            return ids;
        }
    }
}
