# Server-Side Horror 5.4 • Behavior reference

**Scope** · Minecraft Java 1.20.1, Fabric, Modrinth file [ImvtSIzV](https://modrinth.com/mod/server-side-horror/version/ImvtSIzV), [source commit 6d22ba6](https://github.com/Mars-The-Planet/server-side-horror/tree/6d22ba6eb4e4dca272bb03d157e5748237d7d171). Mars published the code under [MIT](LICENSE.txt). These notes describe the upstream release. See [the fork notes](README.md) for changes in Night Signals.

**Evidence** · The downloaded JAR matched Modrinth’s SHA-512. I used its Fabric manifest, compiled configuration and command classes, structure registrations and decoded structure templates alongside the matching source branch. The rules below describe code paths and template contents. Actual visibility, redstone outcomes, and timing under server load require live playtesting.

## What happens in a fresh world

For the first 72,000 ticks the regular player and server event rolls are suppressed. On tick 72,001 they become eligible. That is just over an hour at 20 ticks per second, regardless of how many nights the players sleep through. Joining an older world can skip the wait entirely. Chat recording, old village generation, manual commands and the optional wake-up fire use separate paths.

Each eligible player's tick independently checks 15 effects. Another two checks run once per server tick for fake visitors. Wake-up, login and level-time hooks provide four more triggers. That makes **21 chance settings**. There is no global scare cooldown, isolation requirement, sanity meter, escalating aggression, chase AI or scripted sequence. Rolls can coincide. Creative players and spectators are not explicitly excluded by the player hook.

A chance of N means a uniform 1-in-N attempt. Zero and negative denominators never succeed. At 20 TPS divide N by 1,200 for the mean minutes per attempt. These are independent random trials. A mean of 100 minutes still gives about a 45% chance of a roll in one hour. Failed location, profile or history checks can consume successful rolls without any visible effect.

With all default player checks enabled except leaf removal, one player averages one successful roll every **30.28 minutes** across those checks. With four players the combined rate is about one every **7.57 minutes**. This excludes the two global visitor checks and all non-tick triggers. Each global visitor type averages one attempt per 10 hours, independent of player count.

Sources · [Player tick and wake-up](https://github.com/Mars-The-Planet/server-side-horror/blob/6d22ba6eb4e4dca272bb03d157e5748237d7d171/common/src/main/java/com/mars/serversidehorror/mixin/ServerPlayerMixin.java) · [Server tick and chat](https://github.com/Mars-The-Planet/server-side-horror/blob/6d22ba6eb4e4dca272bb03d157e5748237d7d171/common/src/main/java/com/mars/serversidehorror/mixin/MinecraftServerMixin.java) · [All 51 defaults](src/main/java/com/mars/serversidehorror/ServersideHorrorConfig.java)

## Event ledger

Each name below has an `_enable` field and a `_chance` field. The wake-up denominator uses `burn_down_house_chance_per_wake_up`. Only three of the 21 events start disabled.

| Per-player tick key | 1 in | Mean minutes | What a successful roll requests |
|---|---:|---:|---|
| herobrine_starer | 120,000 | 100 | Hidden-name watcher using the MarsThePlanet_ profile |
| starer | 420,000 | 350 | A named watcher from the configured list |
| random_starer | 420,000 | 350 | A named watcher from saved player history |
| jumpscare | 1,080,000 | 900 | Queue a particle face until the player stands still |
| break_torches | 720,000 | 600 | Break a cluster of concealed normal torches |
| replace_torches | 720,000 | 600 | Convert a cluster to redstone torches |
| random_lightning | 1,800,000 | 1,500 | Queue a real bolt until the player has open sky |
| fake_mining | 500,000 | 416.7 | Queue a two-block-high path of block-breaking sounds |
| fake_steps | 500,000 | 416.7 | Queue step sounds along a horizontal line |
| setting_up_new_traps | 1,500,000 | 1,250 | Try one small trap on flat, concealed terrain |
| removing_leaves | 2,000,000 | 1,666.7 | **Off** · delete nonpersistent leaves |
| random_signs | 500,000 | 416.7 | Place one standing oak sign |
| heads_from_list | 800,000 | 666.7 | Place a skull named for a configured profile |
| scary_sound | 1,000,000 | 833.3 | Play one randomly positioned ambient sound |
| random_heads | 800,000 | 666.7 | Place a skull named for a previous player |

| Other key | 1 in | When it rolls |
|---|---:|---|
| fake_joiner | 720,000 | Once per server tick after grace, previously seen offline player |
| random_fake_joiner | 720,000 | Once per server tick after grace, configured fictional visitor |
| joining_on_bedrock | 70 | **Off** · Overworld login after grace |
| joining_in_dungeon | 140 | Overworld login after grace |
| burn_down_house | 100 | **Off** · non-immediate wake-up, no grace check |
| long_night | 75 | Eligible level tick at absolute day time 18,000, subject to the bug below |

## Watchers, impersonation and saved data

**Watchers.** The server searches a cube of ±40 blocks around the block the player stands on. It needs two empty blocks over an occluding support, excludes the center and four cardinal neighbors at the same height, and checks line of sight. A candidate can be behind the player. A random candidate is chosen. Secondary sightings use ±20 instead. Players can see a stationary figure oriented toward the target's initial position. It never walks, attacks, mines or chases. The packets go to the entire player list with no recipient dimension filter. The fake is never added as a normal mob.

A watcher lasts up to 24,000 ticks (20 minutes). Any real player with line of sight whose normalized aim dot product exceeds `1 − 1.5 / distance` reduces its remaining lifetime to at most ten ticks, about half a second. The hidden-name variant uses a scoreboard team called `noTags`. This can conflict with another scoreboard system. Removing a fake does not immediately restore previous team membership.

**Identity selection.** The history path reads UUID-named files under world/playerdata and resolves them in the profile cache. Watchers and heads can reuse online names. A historical TAB visitor excludes currently online names. The configured TAB path does not enforce this exclusion. Profile textures are fetched synchronously using Mojang profile and session services, with two-second connect and read timeouts per request. Successful results are cached in memory. A failed lookup falls back to MarsThePlanet_. If that fails, spawning stops.

**TAB visitors.** A successful visitor broadcasts a yellow join line, creates a random UUID and sends player-list packets. No body appears in the world. The lifetime is 600–59,999 ticks, roughly 30 seconds to 50 minutes. A historical visitor has a 50% chance to schedule one message from the saved global pool if nonempty. It can repeat someone else's words. A configured visitor always schedules one line chosen from its semicolon-separated name and message entry. It speaks between tick 1 and the tick before departure. All players receive the departure line and TAB removal. Manually added visitors are silent.

**Recording.** The server's chat logging hook stores distinct plain-text strings with no size limit, even during grace and even with fake visitors disabled. It stores no separate speaker-to-message association. The Overworld file is normally `world/data/saved_data_horror.dat`. Its keys are `player_messages` and `long_night`. The command `/resetMessages` clears stored lines but leaves already scheduled dialogue intact. The transient fake players, live queues and skin cache are not serialized. Tell server members about chat replay before enabling this on a shared server.

Source · [Upstream effect implementation](https://github.com/Mars-The-Planet/server-side-horror/blob/6d22ba6eb4e4dca272bb03d157e5748237d7d171/common/src/main/java/com/mars/serversidehorror/CommonClass.java) · [Persistence](src/main/java/com/mars/serversidehorror/SavedDataHorror.java)

## Sound and visual effects

- **Particle scare.** A pending scare waits for identical XYZ coordinates across three consecutive player ticks. Turning is allowed. The original draws an 8×8 colored dust face perpendicular to the view 1.1 blocks ahead of the eyes at 0.15-block spacing. It sends 50 passes plus extra white eye particles in a single burst, 3,400 targeted particle calls. A nearby cave sound can also be heard by bystanders. This is world-space, so looking away or moving changes what you see.
- **Phantom mining.** Search ±10 on each axis for a nonair block surrounded on all six sides by nonair, with squared distance at least 11. Pick a horizontal direction and queue up to nine pairs of blocks, each two high. No blocks break. The sound uses the actual block type at playback. The loop rerolls the length limit every iteration, so it can produce zero sounds.
- **Phantom steps.** Search ±10 for air with air above *and below* at least two blocks away, then advance horizontally up to 19 steps with the same rerolled-limit behavior. The code samples the current block, even when it is air. Results can sound wrong for the floor. This is not a pathfinding or pursuit system.
- **Timing.** Shared hash maps key the sound queues by block position. Steps run about every eight ticks and mining every eleven when continuously queued. Iteration order can scramble the path. Players in earshot can hear them. Entries at the same coordinates can overwrite each other, even across dimensions. Processing uses the target's current dimension.
- **Scary sound.** The 16 built-in options include two bell sounds, TNT ignition, explosion, Creeper priming, arrow, trident and crossbow impacts, four polar bear sounds, dragon fireball explosion, bottle shatter, Ghast scream and Allay death. Each axis is offset independently from −16 to +15. Some sources may be out of hearing range. Volume and pitch are both 1. The selected sound alone causes no damage.

## World changes

Visibility checks for torches, signs, skulls and fire use a ray from the player's eyes to a block center, ignoring fluids. A block behind the player in open space still counts as visible. The maximum search distance is a cube half-width and the inner exclusion is spherical. Far corners can exceed the nominal radius.

- **Torch removal.** Choose an obscured standing or wall torch in a ±30 cube, excluding the nearest ten blocks. Add eligible torches in a ±15 cube around it. Destroy one about every 11 ticks, dropping items. Attempt a secondary hidden-name watcher.
- **Torch replacement.** Same method using ±60 and an inner exclusion of 30, then a ±15 cluster. Replace with redstone torches and preserve wall orientation. The redstone can activate nearby builds. Two wood-break sound calls occur on a valid conversion. Also attempts a watcher.
- **Signs and heads.** Pick an obscured dry air block with sturdy support in a ±30 cube, outside ten blocks. Randomize rotation among 16 orientations. A sign uses four front lines of configured text. A skull gets a profile name and random UUID. Skin resolution may fail. An empty sign list can leave a blank sign and a string with fewer than four split lines can throw an exception.
- **Lightning.** A pending strike retries until the target can see the sky. It creates a real lightning entity at the player's position regardless of weather. Damage, fire and normal lightning effects are possible. It then attempts a watcher.
- **Leaf removal.** Scan a 201×201×201 cube, skipping the central 30-block radius. Nonpersistent leaves become air without drops. Persistent leaves survive. The scan covers up to 8,120,601 positions.
- **Wake-up fire.** On qualifying wake-up, try a hidden air block within ±8 next to a block that lava can ignite. Place actual fire and play flint-and-steel audio. A watcher attempt follows even if no ignition site exists. There is no check that the location is a house.
- **Bedrock login.** On an eligible login the server places bedrock at Y=319 and moves the player to Y=320 with X/Z truncated toward zero and centered. It leaves the platform in place.
- **Dungeon login.** Search outward from the login coordinates to 80 blocks for a volume of pure deepslate starting at Y=−59. The original 5×5×5 room contains four redstone torches and a chain. Place the room and teleport the player to its center at Y=−58. No match means no teleport. Both login checks can succeed, with the dungeon evaluated second. The hook also handles first-time joins.
- **Long night.** The source compares total day time directly with 18,000 instead of taking it modulo 24,000. In a normal new world the first midnight occurs before grace expires and subsequent midnights miss the equality. Consequently the advertised 1-in-75 event normally never starts automatically. Once active, it changes the daylight-cycle gamerule and each eligible level tick rolls 1 in 12,000 to release it. The state is shared across dimensions. The command sets day time to 17,999 and marks the effect active. Turning the event toggle off does not clear an already active night.

Sources · [Login](src/main/java/com/mars/serversidehorror/mixin/PlayerListMixin.java) · [Level time](https://github.com/Mars-The-Planet/server-side-horror/blob/6d22ba6eb4e4dca272bb03d157e5748237d7d171/common/src/main/java/com/mars/serversidehorror/mixin/ServerLevelMixin.java)

## Structures and traps

There are three distinct placement systems. The counts below come from the actual 5.4 release. A template describes component blocks and connections, so mechanical outcomes are inferred where redstone, terrain, or jigsaw assembly determines the result.

**Natural traps.** The [structure set](src/main/resources/data/serversidehorror/worldgen/structure_set/traps.json) registers 17 weighted starts with random spread, spacing 16 chunks, separation 8 and salt 18052011. These weights are relative selection weights subject to biome and placement checks. They are not percentages. By default both `traps_enable` and `grace_period_applies_to_traps` are true. The structure hook also vetoes generation until its shared level reference is populated. Suppressed starts do not retroactively populate existing chunks.

| ID | Weight | Upstream contents and likely mechanism |
|---:|---:|---|
| 1 | 10 | Pressure plate with four iron doors, slab and obsidian footing. Intended to hold the person who steps inside. |
| 2 | 20 | Plate over gravel, a TNT connection and a narrow 40-block shaft with pointed dripstone. |
| 3 | 20 | An oak tree hides an upward observer connected to five TNT minecarts. Oak biomes only. |
| 4 | 20 | Desert sand cover with a birch plate. Links to a 40-block pit with signs, TNT and nine spikes. |
| 5 | 20 | Gravel and a stone plate over the same wide pit. Restricted to windswept gravelly hills. |
| 6 | 1 | Mossy ruin with ordinary and trapped loot chests. A 33-block lower section contains slime, a sticky piston, redstone and obsidian. |
| 7 | 10 | Cake behind a ring of eight pressure plates, twelve iron doors and a slab ceiling. |
| 8 | 20 | Birch tree, observer, TNT and nine concealed lava blocks. Birch biomes only. |
| 9 | 10 | Desert diamond-ore bait, sand, a hanging-sign connection and a broad 35-block pit with 109 spikes. |
| 10 | 15 | A trapped chest with white glass panes over a five-cart explosive module. |
| 11 | 20 | An exposed pressure plate connected to the five-cart module. |
| 12 | 1 | Diamond ore in an obsidian enclosure with tripwire, pistons, observers and 16 dispensers. Twelve carry TNT and four carry water buckets. |
| 13 | 8 | Trapped chest surrounded by four torch markers with explosive minecarts underneath. |
| 14 | 20 | Red sand and acacia plate over the wide pit. Restricted to the red-sand biome tag. |
| 15 | 1 | Deepslate chamber containing chests, tripwire, observers and ten sticky pistons. A connected 31-block lower section contains buttons and dripstone. |
| 16 | 8 | Torch-ringed trapped chest with bonus-chest loot. No linked explosive module in this template. |
| 17 | 5 | Trapped chest containing colored items, string and TNT. An underlying TNT block links to an observer and three explosive carts. |

**Small traps.** The separate `setting_up_new_traps_enable` roll chooses one of four templates uniformly. It searches square rings from 80 blocks inward in loaded chunks. The whole footprint needs equal ground height, solid upper faces and empty space. Only the origin and the block immediately above it are tested for concealment. The small trap can appear in an already explored area. Disabling natural traps alone leaves this event enabled.

1. A four-door pressure-plate cage.
2. A cake surrounded by pressure plates, doors and slabs.
3. A blackstone puzzle with water and lava cauldrons, honey, trapdoors, arrows and signs.
4. A barrel arrangement containing rails, an observer marker and three TNT minecarts.

**Abandoned villages.** A separate set uses spacing 100 chunks, separation 30 and salt 2000. Its town-center well connects to gravel roads, lamps, farms, huts, houses, butcher, library, church and blacksmith pieces. The village uses the plains village biome tag. It has its own enable flag and no grace check. An operator trying to locate a disabled structure gets an error.

**Hidden implementation detail.** The original furnace tick hook processes special input items as structure markers. Bedrock, structure void and structure blocks generate stair combinations. A jigsaw becomes an observer and a barrier becomes a torch. This applies across the world except for two explicitly named development worlds. Custom maps or other mods that put these normally inaccessible items into furnace inputs can trigger it.

Source · [World-generation data and templates at the audited commit](https://github.com/Mars-The-Planet/server-side-horror/tree/6d22ba6eb4e4dca272bb03d157e5748237d7d171/common/src/main/resources/data/serversidehorror)

## Operator commands

All 18 command roots require permission level 2. Names are case-sensitive. Targets accept vanilla player selectors. Most commands call helpers or add queue entries directly, so an event toggle or grace period does not prevent a manual request. A success response can mean only that a request was made.

| Syntax | Effect |
|---|---|
| `/addFakeJoiner <name>` | Silent TAB visitor with arrival and departure messages. |
| `/listFakeJoiner` | Names, UUIDs and clickable removal controls for active TAB visitors. |
| `/removeFakeJoiner <uuid>` | Broadcast departure and cancel pending speech. |
| `/spawnFakePlayer <targets> <name> <radius> <hideNametag>` | Try to create one watcher near each target. Use true or false. The separate bare form reads a missing targets argument in upstream 5.4. |
| `/hitPlayerLightning <targets>` | Queue real lightning until sky access. |
| `/particleJumpScare <targets>` | Queue the visual until stationary. |
| `/setLongNight` | Mark a long night active and set time to 17,999. |
| `/breakTorches <targets> <min> <max>` | Queue a break cluster. |
| `/replaceTorches <targets> <min> <max>` | Queue a redstone replacement cluster. |
| `/fakeMining <targets>` | Try to queue a mining path. |
| `/fakeSteps <targets>` | Try to queue a step path. |
| `/setupNewTrap <targets>` | Attempt a small trap. |
| `/startRandomFire <targets> <radius>` | Try to ignite a hidden flammable location. |
| `/removeLeaves <targets> <max> <min>` | Delete eligible foliage. Watch the reversed radius order. |
| `/placeSign <targets> <max> <min>` | Place a sign using configured text. |
| `/placeHead <targets> <name> <max> <min>` | Place a skull with the specified identity. |
| `/playScarySound <targets> <radius>` | Pick a sound from the config and randomize the source position. |
| `/resetMessages` | Empty the saved chat pool across the server. |

[Command source](src/main/java/com/mars/serversidehorror/CommandRegistry.java) · [Upstream project](https://modrinth.com/mod/server-side-horror)

## Implications for the combined mod

1. Keep one scheduler across mods. A roll per player makes a busy server substantially louder. Track perceived events separately from failed attempts.
2. Store a dimension key, position, actor UUID and expiry with each pending action. Keying solely by position can collide between worlds. Clear queued state on disconnect and shutdown.
3. Move profile lookup off the tick thread and budget large scans over multiple ticks. A ±60 cube alone contains 1,771,561 positions. Synchronous network requests may also stall every player.
4. Give the server an explicit chat retention switch, a cap and a way to cancel queued dialogue. Avoid replaying real chat by default in a future public release.
5. Keep damage, block edits, impersonation and teleportation separately configurable. Before combining with another mod, test interactions with claimed land, redstone builds, scoreboard teams and custom dimensions.
