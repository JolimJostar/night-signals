# Night Signals 0.4.15 for Minecraft Java 26.3

Night Signals runs in singleplayer and on dedicated Fabric servers. A dedicated server can accept vanilla Java clients. The release targets Java 25 and Fabric Loader 0.20.1. It works with or without Fabric API. Install only [the mod JAR](releases/night-signals-26.3-0.4.15.jar). It shares the mod ID `serversidehorror` with its predecessor.

## Multiplayer events

**Long night affects the whole server.** It still uses one Overworld clock and one chance roll at midnight. More players online do not make it more likely.

Each player gets separate rolls for personal events, including fake visitors. Only the targeted player sees their fake joins, visitor messages, watchers and jumpscares or hears their phantom footsteps, mining and scare sounds. Only the intended viewer can dismiss a watcher by looking at it. Two players standing together can have different scares at the same time.

Torch changes and mining sequences have separate queues and timers for each player. Each player's pending events clear on death, disconnect or dimension change. Real block edits, fire, lightning, traps and generated structures remain part of the shared world.

Use `/horror stop` in game to clear your own events. Use `/horror stop all` or the console command `horror stop` to clear everyone's events and release long night. Neither command rolls back world edits or resets jumpscare rotations.

## Phantom mining

Natural mining starts 6–12 blocks away. It skips outdoor daylight in the Overworld. Roofs and caves provide shelter, tree leaves alone do not. Use `/horror mining` to test in daylight. It tries seven blocks behind you first, then looks for another valid start.

Each two-block-high section needs two full, breakable blocks without fluid. The miner rechecks the ground before each sound. It chooses a closer neighboring section after each pair and tries another route around gaps. It stops if the path is blocked, you move more than 14 blocks away, or it completes 18 sections. No blocks are removed.

Dirt and gravel use an unenchanted diamond shovel, taking 2 and 3 ticks respectively. Other blocks use an Efficiency V diamond pickaxe. Timing assumes a player on dry ground without status effects. Stone takes 2 ticks, deepslate 3 and obsidian 45. Pitch varies by up to 5% at fixed volume. Only the 2–4 tick gap between blocks varies, with no random hesitations.

Looking at the sound for a second, moving 1.5 blocks toward it or digging in its direction triggers one response. The miner stops (35%), pauses for 4–9 seconds (30%), waits for you to look away (25%) or shortens the gap to one tick (10%). Break times stay the same.

When the miner gets within about two blocks, it falls silent (55%), places a private redstone torch behind you (25%), retreats with footsteps (15%) or triggers a sprint from behind (5%). The torch needs empty space and a supporting block. Only you see it and hear it being placed. It cannot power redstone. It disappears after 30 seconds or when you stop the event.

## Footsteps

Run `/horror steps` on solid ground. The walk starts seven blocks behind you and follows a fixed line, one step every eight ticks. Automatic events and `/fakeSteps <targets>` start with a random nearby walk instead. Both openings lead to the same sprint.

After the last walking sound, the game waits 100–200 ticks (5–10 seconds at 20 TPS). Six steps close from eight blocks behind you to three. Each step follows your current position and facing, at [normal sprint speed](https://minecraft.wiki/w/Sprint) on level ground. Both phases use the Blocks sound channel so Presence Footsteps can stay enabled. The sprint adds slight pitch variation.

Both phases search from two blocks above foot level down to six below, skipping columns without a solid surface. Walking steps use 135% of the surface's base volume. Sprinting steps use 150%. Only the target hears it. Each player's sequence runs independently, even at the same coordinates. While a sequence is active, the game ignores new triggers for that player. Leaving the world, dying or changing dimensions cancels that player's sequence. Run `/horror stop` to cancel your walk or pending sprint.

## Jumpscare rotation

Run `/horror jumpscare` to shuffle **1 Split mask, 3 Bloodshot, 4 Splinter, 6 The Swarm and 7 The Seam**. Each random draw picks from the designs that player has yet to see. Once the player has seen all five, the cycle resets. The first random draw of a new cycle avoids the last design shown. Automatic scares and commands share the same progress. A numbered command always shows the requested design and counts it toward the cycle if it belongs to the pool.

The world saves each player’s default cycle by UUID, including the last design shown. Progress survives reconnects and normal restarts. Existing worlds begin with a fresh cycle on upgrade from 0.4.3. Custom pools last for the current session. A design shared by a custom pool and the default five counts toward both. All eight numbered designs are available on demand in [the command guide](COMMANDS.md#jumpscare-designs).

Try the revised **2 The Throat** and **5 Starless** with `/horror jumpscare 2` and `/horror jumpscare 5`. These two and **8 False Heaven** stay outside the default rotation. To try just the two revisions in your current session, run `/horror jumpscare pool 2 5` and then `/horror jumpscare`. Use `/horror jumpscare pool default` to restore your favorites. Run `python tools/eldritch.py` before building to regenerate the curves for designs 2, 5, 7 and 8.

## Java and Bedrock particles

Install Night Signals on the Fabric server. Players joining that server need no client mod or resource pack. For solo play, Prism loads the same JAR for the integrated server.

* Java jumpscares use the particle limiter override. They remain visible on vanilla 26.3 with Particles set to Minimal. Other effects and the player's settings are unchanged.
* With Geyser-Fabric on the same server, Night Signals checks the player's UUID through the Geyser API at the start of each scare. No custom Geyser extension is required. If the API is missing or unavailable, the Java pattern is used. A separate Geyser proxy alone does not expose this API to the Fabric server.
* The Bedrock pattern sends one particle per point, with nearby points for wide areas and a maximum of 192 per reveal frame. Geyser maps the dust to built-in Bedrock particles. Bedrock controls final visibility and size. Java's override does not carry through.
* Test an individual Bedrock player from the server console with `execute as .Nickname run horror jumpscare 7`, using their exact online name. Repeat with design 1 to check the broadest shapes. Both the particles and the cave sound target that player. The jumpscare uses two synchronized layers of the same cave sound on the Ambient channel. Footsteps and other ambient effects keep their usual levels.

## Singleplayer

For the local Prism Launcher 26.3 instance, close Minecraft and run `./tools/install-prism.ps1` from PowerShell. Add `-WhatIf` to preview the change. The script checks the release metadata and SHA-256, installs the current JAR, and removes superseded Night Signals JARs from the same instance, including disabled copies. Matching [archived versions](releases/README.md) remain available outside Prism. The script saves unarchived copies under `build/prism-backups/`.

Place the JAR in the Fabric instance's mods folder, disable older Night Signals and Server-Side Horror builds, then fully restart Minecraft. In your own world, run `/horror help` and `/horror jumpscare`. The world owner can use all 24 subcommands with cheats off. Other players need gamemaster permissions. The older operator commands still use the standard permission check.

## Dedicated server

Back up the world and stop the server before changing its mods. Keep a single Night Signals JAR in `mods/` and remove any earlier Server-Side Horror JAR from that folder. Restart the server after installation or configuration changes.

**To test manually**, copy [the manual-only configuration](examples/manual-only/serversidehorror.json) to `config/serversidehorror.json` before starting. Save any existing configuration first. The preset disables random events, join and wake-up hazards, and the mod's natural traps and villages. Manual commands can still permanently change the world. See [the command guide](COMMANDS.md).

**To play with automatic events**, use [the default configuration](examples/serversidehorror.json) or allow the mod to create it on first start. The grace period uses the age of the world. An existing world older than 72,000 game ticks can see immediate events. Automatic effects include torch removal, lightning, dungeon teleports, and trap placement. New structure generation affects newly generated chunks. Stop does not undo edits.

## Server administration

Run `horror help` from the server console or `/horror help` as an in-game operator with gamemaster permissions. For a first sound test from the console, use `execute as PlayerName run horror steps` with a connected player standing on solid ground. Run `horror stop all` to clear active effects server-wide. A command permission check protects the entire command tree.

Real-chat capture and replay are off by default. Set the JVM flag `-Dnightsignals.disableChatHistory=false` before `-jar` only if your players are aware of the recording and replay. The setting affects this mod's own storage. Minecraft's normal server logs are independent. The configured fictional visitor messages still work.

## Build and test

Use Python 3.10 or later with JDK 25 tools on PATH. The build verifies the 26.3 server bundle and pinned Fabric libraries, reusing local Prism libraries where available. No Minecraft code is packaged in the mod.

```sh
python build.py --test
python build.py --test --fabric-api /path/to/fabric-api-0.170.0+26.3.jar
```

The build places the mod in `build/libs/`. The test driver runs only from a temporary test JAR. It creates an isolated Minecraft GameTest world with simulated players, checks personal packet delivery, concurrent queues, watcher gaze, the shared clock, terrain, sprint timing and cancellation, verifies the permission gate, exercises all 21 manual events and both return trips, and loads all 46 structure templates. Test logs go to `build/test-loader.log` and `build/test-api.log`.

The server tests check both packet paths with a simulated Geyser session, including the event budget, timing, Java fallback and recovery. Test-only classes stay out of the release.

These tests cannot establish what a connected client sees or hears, Bedrock translation through Geyser, compatibility with a complete third-party modpack, or natural trap frequency. Skin resolution runs asynchronously. A watcher may initially use a default appearance. Large block scans can still affect tick time.

## Credits

This port continues the supplied Night Signals 0.2.0 project. It includes work adapted from [Server-Side Horror 5.4 by Mars](https://github.com/Mars-The-Planet/server-side-horror/tree/6d22ba6eb4e4dca272bb03d157e5748237d7d171) under the [MIT license](LICENSE.txt). [BEHAVIOR.md](BEHAVIOR.md) covers the upstream 1.20.1 version. The 26.3 port uses the original Night Signals mask and 46 generated templates.
