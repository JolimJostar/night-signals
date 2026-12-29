package com.mars.serversidehorror;

import com.google.gson.*;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Preserve the existing flat config format without requiring extra mods in a solo instance. */
final class ConfigFile {
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();

    static void load(Path file) {
        try {
            boolean existing = Files.isRegularFile(file);
            JsonObject config = existing ? JsonParser.parseString(Files.readString(file)).getAsJsonObject() : new JsonObject();
            for (Field field : ServersideHorrorConfig.class.getFields()) {
                if (!Modifier.isStatic(field.getModifiers()) || Modifier.isFinal(field.getModifiers())) continue;
                String key = field.getName();
                if (!existing) {
                    config.add(key, JSON.toJsonTree(field.get(null)));
                } else if (config.has(key)) {
                    try {
                        Object v = JSON.fromJson(config.get(key), field.getGenericType());
                        if (v == null || (v instanceof List<?> l && l.contains(null))) throw new JsonParseException(key);
                        field.set(null, v);
                    } catch (RuntimeException badValue) {
                        Constants.LOG.warn("Ignoring invalid config entry {}", key);
                    }
                }
            }
            // Old manual-only presets have no mimic key. Do not enable a new random event there.
            if (existing && !config.has("mimic_steps_enable"))
                ServersideHorrorConfig.mimic_steps_enable = ServersideHorrorConfig.fake_steps_enable;
            if (existing && !config.has("stuck_door_enable"))
                ServersideHorrorConfig.stuck_door_enable = ServersideHorrorConfig.fake_steps_enable;
            if (existing && !config.has("haunted_doors_enable"))
                ServersideHorrorConfig.haunted_doors_enable = ServersideHorrorConfig.fake_steps_enable;
            if (existing && !config.has("haunted_chests_enable"))
                ServersideHorrorConfig.haunted_chests_enable = ServersideHorrorConfig.fake_steps_enable;
            if (!existing) {
                Files.createDirectories(file.getParent());
                Files.writeString(file, JSON.toJson(config));
            }
        } catch (Exception ex) {
            Constants.LOG.warn("Unable to load Night Signals configuration at {}", file, ex);
        }
    }
}
