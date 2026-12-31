package com.mars.serversidehorror;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.server.level.ServerPlayer;

/** Server-local operator feedback restriction. Never widen the audience when a file cannot be read. */
public final class AdminFeedback {
    private static String recipientName;

    static void load(Path file) {
        if (Files.notExists(file)) {
            recipientName = null; // No local restriction.
            return;
        }
        recipientName = "";
        try {
            if (Files.size(file) > 128) throw new IOException("Expected one player name");
            var name = Files.readString(file).strip();
            if (!name.matches(ConfigReader.NAME)) throw new IOException("Expected one player name");
            recipientName = name;
        } catch (IOException failure) {
            Constants.LOG.error("Operator feedback copies suppressed. Check {} and restart.", file, failure);
        }
    }

    public static boolean allows(ServerPlayer recipient) {
        return recipientName == null || recipientName.equals(recipient.getGameProfile().name());
    }
}
