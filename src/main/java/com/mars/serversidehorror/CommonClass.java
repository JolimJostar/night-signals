package com.mars.serversidehorror;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Small server-wide primitives. No event implementations or player state live here. */
public final class CommonClass {
    static final RandomSource worldRandom = RandomSource.create();

    public static void init() {
        var file = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("serversidehorror.json");
        loadFeedbackRecipient(file.resolveSibling("night-signals-admin.txt"));
        var result = ConfigFile.load(file);
        Text.load(file.resolveSibling(Text.FILE));
        if (result.error() == null) {
            Constants.LOG.info("Night Signals loaded {} from {}", ConfigFile.status(), file);
        } else Constants.LOG.error("Night Signals events disabled. Check {}. {}", file, result.error());
    }

    // Keep operator identity server-local and independent of event settings and command permissions.
    private static String feedbackRecipient;

    static void loadFeedbackRecipient(Path file) {
        if (Files.notExists(file)) {
            feedbackRecipient = null; // No local restriction.
            return;
        }
        feedbackRecipient = ""; // An unreadable or invalid restriction must never widen the audience.
        try {
            if (Files.size(file) > 128) throw new IOException("Expected one player name");
            var name = Files.readString(file).strip();
            if (!name.matches(ConfigReader.NAME)) throw new IOException("Expected one player name");
            feedbackRecipient = name;
        } catch (IOException failure) {
            Constants.LOG.error("Operator feedback copies suppressed. Check {} and restart.", file, failure);
        }
    }

    public static boolean allowAdminCopy(ServerPlayer recipient) {
        return feedbackRecipient == null || feedbackRecipient.equals(recipient.getGameProfile().name());
    }

    public static boolean historyEnabled() {
        var settings = Settings.current();
        if (!settings.enabled || !settings.privacy.recordChat()) return false;
        String override = System.getProperty("nightsignals.disableChatHistory");
        return override == null || "false".equalsIgnoreCase(override);
    }

    static boolean chanceOneIn(int denominator) { return chanceOneIn(worldRandom, denominator); }

    static boolean chanceOneIn(RandomSource random, int denominator) {
        return denominator > 0 && random.nextInt(denominator) == 0;
    }

    /** Only finished chunks on the server thread qualify. Never wait for a ticket to finish loading. */
    static boolean loadedArea(ServerLevel level, int x0, int z0, int x1, int z1) {
        var chunks = level.getChunkSource();
        int lastX = Math.max(x0, x1) >> 4, lastZ = Math.max(z0, z1) >> 4;
        for (int x = Math.min(x0, x1) >> 4; x <= lastX; x++)
            for (int z = Math.min(z0, z1) >> 4; z <= lastZ; z++)
                if (chunks.getChunkNow(x, z) == null) return false;
        return true;
    }

    public static boolean canSeeBlock(ServerPlayer player, BlockPos pos) {
        ServerLevel world = player.level();
        var eye = player.blockPosition();
        // Unknown terrain is never a safe candidate for a concealed placement.
        if (!loadedArea(world, eye.getX(), eye.getZ(), pos.getX(), pos.getZ())) return true;
        ClipContext ctx = new ClipContext(player.getEyePosition(), Vec3.atCenterOf(pos), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player);
        HitResult result = world.clip(ctx);

        if (result.getType() == HitResult.Type.MISS) {
            return true;
        }
        if (result.getType() != HitResult.Type.BLOCK) {
            return false;
        }
        return ((BlockHitResult) result).getBlockPos().equals(pos);
    }
}
