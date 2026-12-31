package com.mars.serversidehorror;

import com.mars.serversidehorror.mixin.DisplayAccessor;
import com.mars.serversidehorror.mixin.TextDisplayAccessor;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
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
    private record Dot(double x, double y, int color) {}
    private record Pattern(List<Strip> strips, int width, int height, List<Dot> dust) {}
    private final Pattern pattern;

    ScareMask(List<Jumpscares.Cell> cells) {
        var layers = cells.stream().sorted(Comparator.comparingDouble(Jumpscares.Cell::z).reversed()).toList();
        pattern = raster(layers);
    }

    private static Pattern raster(List<Jumpscares.Cell> cells) {
        var rows = new TreeMap<Integer, TreeMap<Integer, Integer>>();
        for (var cell : cells) {
            double x = cell.x(), y = cell.y();
            double radius = cell.r() * .73;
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
        int width = right - left + 1, height = rows.lastKey() - rows.firstKey() + 1;
        return new Pattern(List.copyOf(strips), width, height, dust(rows, left, width, height));
    }

    // Geyser translates dust RGB and position, but not size. Resample once into a bounded
    // grid, keeping bright eyes and teeth when several source pixels share a particle.
    private static List<Dot> dust(TreeMap<Integer, TreeMap<Integer, Integer>> rows, int left, int width, int height) {
        double scale = Math.sqrt(512.0 / (width * height));
        int w = (int)(width * scale), h = (int)(height * scale);
        var dots = new ArrayList<Dot>();
        for (int y = 0; y < h; y++) {
            int top = rows.firstKey() + sourceStart(y, height, h);
            int bottom = rows.firstKey() + sourceEnd(y, height, h);
            for (int x = 0; x < w; x++) {
                int start = left + sourceStart(x, width, w);
                int end = left + sourceEnd(x, width, w);
                int best = -1;
                for (int j = top; j < bottom; j++) {
                    var row = rows.get(j);
                    if (row == null) continue;
                    for (int i = start; i < end; i++) {
                        Integer rgb = row.get(i);
                        if (rgb != null && (best < 0 || brightness(rgb) > brightness(best))) best = rgb;
                    }
                }
                if (best >= 0) dots.add(new Dot(((x + .5) / w - .5) * width, (.5 - (y + .5) / h) * height, best));
            }
        }
        return List.copyOf(dots);
    }

    // Enlarge small masks by nearest neighbor. For larger ones partition all source
    // pixels among output cells, so even a one-pixel glint participates.
    private static int sourceStart(int index, int size, int count) {
        return size < count ? (2 * index + 1) * size / (2 * count) : index * size / count;
    }

    private static int sourceEnd(int index, int size, int count) {
        return size < count ? sourceStart(index, size, count) + 1 : (index + 1) * size / count;
    }

    private static int brightness(int rgb) {
        return (rgb >> 16 & 255) + 2 * (rgb >> 8 & 255) + (rgb & 255);
    }

    Flash place(EventRun run) {
        var viewer = run.player;
        Vec3 look = viewer.getLookAngle().normalize();
        double yaw = Math.toRadians(viewer.getYRot());
        Vec3 right = new Vec3(-Math.cos(yaw), 0, -Math.sin(yaw));
        Vec3 up = right.cross(look).normalize();
        return darkest(run, look, right, up);
    }

    private record Site(Vec3 offset, int light, boolean backed, boolean preferred, double tie) {}

    // The mask plane has radius < 1.86, so its outer pixels also stay within 40 blocks.
    private static final double FAR = 39.95;
    private static final double NEAR = 12;
    private static final int COLUMNS = 13, ROWS = 9, SAMPLES = COLUMNS * ROWS;

    private Flash darkest(EventRun run, Vec3 look, Vec3 right, Vec3 up) {
        var viewer = run.player;
        var level = viewer.level();
        Vec3 eye = viewer.getEyePosition();
        var sites = new ArrayList<Site>();
        // Shift the grid slightly so repeated views of the same shadow need not hit the crosshair.
        int preferredSide = run.random.nextInt(3) - 1;
        double jitter = run.random.nextDouble() * 2 - 1;
        double dy = (run.random.nextDouble() - .5) * .08;
        // A coprime stride spreads a partial scan across the view. Reserve four corner rays.
        int start = run.random.nextInt(SAMPLES);
        search: for (int i = 0; i < SAMPLES && run.scans.canTrace(5); i++) {
            int slot = (start + 47 * i) % SAMPLES;
            int col = slot % COLUMNS - COLUMNS / 2, row = slot / COLUMNS - ROWS / 2;
            // Keep an exact sightline down narrow corridors. A small tilt at 40 blocks can
            // otherwise move the whole middle row into the floor or just under a ceiling.
            double angle = Math.toRadians(col * 7.5 + jitter);
            Vec3 dir = col == 0 && row == 0 ? look : look.add(right.scale(Math.tan(angle)))
                    .add(up.scale(row * .115 + (row == 0 ? dy * .3 : dy))).normalize();
            int side = Math.abs(col) <= 2 ? 0 : Integer.signum(col);
            double end = FAR;
            while (end >= NEAR && !loaded(viewer, eye, eye.add(dir.scale(end)))) end -= 4;
            if (end < NEAR) continue;
            run.scans.chargeRay();
            var hit = level.clip(new ClipContext(eye, eye.add(dir.scale(end)), ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, viewer));
            boolean wall = hit.getType() != HitResult.Type.MISS;
            double limit = wall ? eye.distanceTo(hit.getLocation()) - .25 : end;
            for (double d = limit; d >= NEAR; d -= 1) {
                if (!run.scans.take()) break search;
                var offset = dir.scale(d);
                var pos = BlockPos.containing(eye.add(offset));
                if (level.isOutsideBuildHeight(pos.getY()) || !level.isEmptyBlock(pos)) continue;
                sites.add(new Site(offset, level.getMaxLocalRawBrightness(pos),
                        wall && limit - d < 2, side == preferredSide, run.random.nextDouble()));
            }
        }
        // Darkness wins. At equal light vary the favored third of the view, then prefer a backdrop.
        sites.sort(Comparator.comparingInt(Site::light).thenComparing(site -> !site.preferred)
                .thenComparing(site -> !site.backed)
                .thenComparingDouble(Site::tie));
        int checks = 0;
        for (var site : sites) {
            if (!run.scans.canTrace(4)) break;
            var flash = facing(pattern, eye, site.offset);
            if (!flash.fits(run, eye)) continue;
            if (flash.clear(viewer, eye)) return flash;
            if (++checks == 4) break; // Cap expensive final silhouette checks in dense cover.
        }
        return null;
    }

    private static Flash facing(Pattern pattern, Vec3 eye, Vec3 offset) {
        double unit = Math.min(3.2 / pattern.width, 1.85 / pattern.height);
        double heading = Math.atan2(-offset.x, offset.z);
        var across = new Vec3(-Math.cos(heading), 0, -Math.sin(heading));
        var vertical = across.cross(offset).normalize();
        return new Flash(pattern, eye.add(offset), across.scale(unit), vertical.scale(unit),
                (float)Math.toDegrees(heading) + 180, (float)Math.toDegrees(Math.asin(offset.normalize().y)));
    }

    private static boolean loaded(ServerPlayer viewer, Vec3 eye, Vec3 center) {
        // Check the entire ray envelope including the mask before any clip or light query.
        int x0 = (int)Math.floor(Math.min(eye.x, center.x) - 2) >> 4;
        int x1 = (int)Math.floor(Math.max(eye.x, center.x) + 2) >> 4;
        int z0 = (int)Math.floor(Math.min(eye.z, center.z) - 2) >> 4;
        int z1 = (int)Math.floor(Math.max(eye.z, center.z) + 2) >> 4;
        var chunks = viewer.level().getChunkSource();
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++)
            if (chunks.getChunkNow(x, z) == null) return false;
        return true;
    }

    record Flash(Pattern pattern, Vec3 center, Vec3 right, Vec3 up, float yaw, float pitch) {
        private Vec3 point(double x, double y) {
            return center.add(right.scale(x)).add(up.scale(y));
        }

        private boolean fits(EventRun run, Vec3 eye) {
            for (int i = 0; i < 4; i++) {
                run.scans.chargeRay();
                double x = (i % 2 == 0 ? -.5 : .5) * pattern.width;
                double y = (i < 2 ? -.5 : .5) * pattern.height;
                if (blocked(run.player, eye, point(x, y))) return false;
            }
            return true;
        }

        private boolean clear(ServerPlayer viewer, Vec3 eye) {
            if (!loaded(viewer, eye, center) || blocked(viewer, eye, center)) return false;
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
            if (GeyserPlayers.isBedrock(viewer.getUUID()) || viewer.getGameProfile().name().startsWith(".")) {
                var dust = new ArrayList<Packet<? super ClientGamePacketListener>>(pattern.dust.size());
                for (var dot : pattern.dust) {
                    var pos = point(dot.x, dot.y);
                    dust.add(new ClientboundLevelParticlesPacket(new DustParticleOptions(dot.color, 1),
                            true, false, pos.x, pos.y, pos.z, 0, 0, 0, 0, 1));
                }
                viewer.connection.send(new ClientboundBundlePacket(dust));
                return null; // Bedrock expires its particles locally. No entity IDs to clear.
            }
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
