# Night Signals 0.4.0-preview for Minecraft Java 26.3

Night Signals runs in singleplayer and on dedicated Fabric servers. A dedicated server can accept vanilla Java clients. The release targets Java 25 and Fabric Loader 0.20.1. It works with or without Fabric API. Install only [the mod JAR](build/libs/night-signals-26.3-0.4.0-preview.jar). It shares the mod ID `serversidehorror` with its predecessor.

## Jumpscare preview

Try the masks in [the numbered guide](COMMANDS.md#jumpscare-designs). Each player gets an independent shuffle. The original split mask stays available as number 1. All variants use ordinary dust particles and the same cave sound. A close wall may hide some particles, so face open space. The images in the screenshots folder show an actual test in a flat world.

## Singleplayer

Place the JAR in the Fabric instance's mods folder, disable older Night Signals and Server-Side Horror builds, then fully restart Minecraft. In your own world, run `/horror help` and `/horror jumpscare`. The world owner can use all 24 subcommands with cheats off. Other players need gamemaster permissions. The older operator commands still use the standard permission check.

## Dedicated server

Back up the world and stop the server before changing its mods. Keep a single Night Signals JAR in `mods/` and remove any earlier Server-Side Horror JAR from that folder. Restart the server after installation or configuration changes.

**To test manually**, copy [the manual-only configuration](examples/manual-only/serversidehorror.json) to `config/serversidehorror.json` before starting. Save any existing configuration first. The preset disables random events, join and wake-up hazards, and the mod's natural traps and villages. Manual commands can still permanently change the world. See [the command guide](COMMANDS.md).

**To play with automatic events**, use [the default configuration](examples/serversidehorror.json) or allow the mod to create it on first start. The grace period uses the age of the world. An existing world older than 72,000 game ticks can see immediate events. Automatic effects include torch removal, lightning, dungeon teleports, and trap placement. New structure generation affects newly generated chunks. Stop does not undo edits.

## Server administration

Run `horror help` from the server console or `/horror help` as an in-game operator with gamemaster permissions. For a first sound test from the console, use `execute as PlayerName run horror steps` with a connected player standing on solid ground. Run `horror stop` to clear active effects server-wide. A command permission check protects the entire command tree.

Real-chat capture and replay are off by default. Set the JVM flag `-Dnightsignals.disableChatHistory=false` before `-jar` only if your players are aware of the recording and replay. The setting affects this mod's own storage. Minecraft's normal server logs are independent. The configured fictional visitor messages still work.

## Build and test

Use Python 3.10 or later with JDK 25 tools on PATH. The build verifies the 26.3 server bundle and pinned Fabric libraries, reusing local Prism libraries where available. No Minecraft code is packaged in the mod.

```sh
python build.py --test
python build.py --fabric-api /path/to/fabric-api-0.170.0+26.3.jar
```

The build places the mod in `build/libs/`. The test driver runs only from a temporary test JAR. It creates an isolated Minecraft GameTest world with a simulated server player, checks the permission gate, exercises all 21 manual events and both return trips, and loads all 46 structure templates. Test logs go to `build/test-loader.log` and `build/test-api.log`.

These tests cannot establish what a connected client sees or hears, Bedrock translation through Geyser, compatibility with a complete third-party modpack, or natural trap frequency. Skin resolution runs asynchronously. A watcher may initially use a default appearance. Large block scans can still affect tick time.

## Credits

This port continues the supplied Night Signals 0.2.0 project. It includes work adapted from [Server-Side Horror 5.4 by Mars](https://github.com/Mars-The-Planet/server-side-horror/tree/6d22ba6eb4e4dca272bb03d157e5748237d7d171) under the [MIT license](LICENSE.txt). [BEHAVIOR.md](BEHAVIOR.md) covers the upstream 1.20.1 version. The 26.3 port uses the original Night Signals mask and 46 generated templates.
