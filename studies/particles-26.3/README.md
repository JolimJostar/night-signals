# Night Signals particle compatibility on 26.3

The installed 0.4.1 JAR and live server were left unchanged. All tests ran locally. The five designs used the current rotation, including the original Wail.

## Java

In [Jumpscares.java](../../src/main/java/com/mars/serversidehorror/Jumpscares.java), the existing call passes false for both flags. For the jumpscare only, change the first boolean to true.

```java
level.sendParticles(player, dust, true, false, pos.x, pos.y, pos.z, count, 0, 0, 0, 0);
```

The [26.3 method signature](https://aldak0.ru/javadoc/26.3.x/net/minecraft/server/level/ServerLevel.html) calls the flags `overrideLimiter` and `alwaysShow`. The 26.3 client bypasses its normal particle filter for the first flag. The second on its own only gives particles a chance to appear on Minimal. This is a per-packet change. Keep normal settings for other events. Client mods and graphics limits can still affect rendering.

A private test copy used this one-line change on the server side. The test client set Minimal and the integrated server received Minimal before each scare. We captured each effect in the same test world with the same camera and the same particle counts. See the [test log](java-test.txt).

| Design | Minimal, original | Minimal, forced | Current Geyser events | One per point per wave |
|---|---|---|---:|---:|
| 1 Split Mask | [View](minimal-1.png) | [View](forced-1.png) | 2,100 | 38 |
| 3 Bloodshot | [View](minimal-3.png) | [View](forced-3.png) | 5,137 | 464 |
| 4 The Wail | [View](minimal-4.png) | [View](forced-4.png) | 4,086 | 362 |
| 6 The Swarm | [View](minimal-6.png) | [View](forced-6.png) | 3,108 | 261 |
| 7 The Seam | [View](minimal-7.png) | [View](forced-7.png) | 9,752 | 1,604 |

## Bedrock through Geyser

I used the [Geyser Fabric 2.12.2 build 1350](https://modrinth.com/mod/geyser/version/lynfGtak) named in the [server inventory](../../../Server-mod-inventory-20261223.md), verified its published SHA-512 and read the commit ID from the JAR. The live server version was not checked.

* Use the optional [Geyser API](https://geysermc.org/wiki/geyser/api/) on the same Fabric server. Check that Geyser is loaded before using `GeyserApi.api().isBedrockPlayer(player.getUUID())`. Keep Geyser references in a separate optional integration class so that Java-only singleplayer works without the API.
* Send standard targeted Java dust particles to the player. Geyser already translates them. The [translator](https://github.com/GeyserMC/Geyser/blob/d5e17f73c5c419af06efccb65988b6c7213cb1ad/core/src/main/java/org/geysermc/geyser/translator/protocol/java/level/JavaLevelParticlesTranslator.java#L40-L60) emits up to 100 Bedrock events per Java packet. A count of zero is a special case that still emits one. The numbers above are predicted level events before batching, not measured network datagrams.
* The [dust mapper](https://github.com/GeyserMC/Geyser/blob/d5e17f73c5c419af06efccb65988b6c7213cb1ad/core/src/main/java/org/geysermc/geyser/level/particle/ParticleMapping.java#L184-L193) emits FALLING_DUST with position and RGB data. It drops size and both flags. No forced-render signal reaches Bedrock via this route.
* Begin with count 1, zero offsets and speed, and a few distinct neighboring positions to thicken key contours. Retain the reveal timing. Try Bloodshot first, then the denser Seam. Verify that color, coverage and motion look right on an actual Bedrock device before tuning density. Repeated events at the same position may change intensity, so the lower counts are a starting point only.
* [DustProbe.java](DustProbe.java) calls the actual built-in Geyser dust mapper with sample coordinates and checks the flags, scale, RGB and position. It uses the translator loop rule for estimated totals. See [results](results.txt). This test does not involve a Bedrock renderer or a live connection.
