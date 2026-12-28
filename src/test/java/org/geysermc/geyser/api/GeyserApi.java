package org.geysermc.geyser.api;

import java.util.UUID;

/** GameTest double only. The release contains no Geyser classes. */
public interface GeyserApi {
    class Session {
        public static UUID bedrock;
        public static boolean unavailable;
    }

    static GeyserApi api() {
        if (Session.unavailable) throw new IllegalStateException("Simulated API outage");
        return id -> id.equals(Session.bedrock);
    }

    boolean isBedrockPlayer(UUID id);
}
