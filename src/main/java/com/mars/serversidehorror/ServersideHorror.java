package com.mars.serversidehorror;

import net.fabricmc.api.ModInitializer;

public final class ServersideHorror implements ModInitializer {
    @Override
    public void onInitialize() {
        var file = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("serversidehorror.json");
        AdminFeedback.load(file.resolveSibling("night-signals-admin.txt"));
        var result = ConfigFile.load(file);
        Text.load(file.resolveSibling(Text.FILE));
        if (result.error() == null) {
            Constants.LOG.info("Night Signals loaded {} from {}", ConfigFile.status(), file);
        } else Constants.LOG.error("Night Signals events disabled. Check {}. {}", file, result.error());
    }
}
