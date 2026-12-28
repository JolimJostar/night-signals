package com.mars.serversidehorror;

import java.lang.reflect.Method;
import java.util.UUID;

/** Optional Geyser public API, resolved once. Never keep a session or UUID classification. */
final class GeyserPlayers {
    private record Access(Method api, Method isBedrockPlayer) {}
    private static boolean warned;
    private static final Access ACCESS = findApi();

    private static Access findApi() {
        try {
            Class<?> type = Class.forName("org.geysermc.geyser.api.GeyserApi", false,
                    GeyserPlayers.class.getClassLoader());
            return new Access(type.getMethod("api"), type.getMethod("isBedrockPlayer", UUID.class));
        } catch (ClassNotFoundException absent) {
            return null;
        } catch (ReflectiveOperationException | LinkageError | SecurityException e) {
            warn(e);
            return null;
        }
    }

    static boolean isBedrock(UUID player) {
        if (ACCESS == null) return false;
        try {
            Object api = ACCESS.api.invoke(null);
            return api != null && Boolean.TRUE.equals(ACCESS.isBedrockPlayer.invoke(api, player));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            warn(e);
            return false;
        }
    }

    private static void warn(Throwable e) {
        if (warned) return;
        warned = true;
        System.getLogger("Night Signals").log(System.Logger.Level.WARNING,
                "Geyser detection unavailable. Using Java jumpscare particles.", e);
    }

    private GeyserPlayers() {}
}
