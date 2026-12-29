package com.mars.serversidehorror;

import com.mars.serversidehorror.mixin.PlayerAccessor;
import com.mojang.authlib.GameProfile;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.*;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.entity.SkullBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.Team;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.mars.serversidehorror.Constants.MOD_ID;
import static com.mars.serversidehorror.ServersideHorrorConfig.grace_period;
import static com.mars.serversidehorror.ServersideHorrorConfig.random_signs_texts;

public class CommonClass {
    public static volatile ServerLevel currentLevel;

    public static RandomSource random = RandomSource.create();

    public static void init() {
        ConfigFile.load(net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("serversidehorror.json"));
    }

    // ------EVENTS------

    public static void particleJumpScare(ServerPlayer target) {
        Jumpscares.show(target, 0);
    }

    // Do not record real players' messages or reuse older history by default.
    public static boolean historyEnabled() {
        return "false".equalsIgnoreCase(System.getProperty("nightsignals.disableChatHistory", "true"));
    }

    public static boolean addFakeJoiner(ServerPlayer target, String name, boolean canBeTalker) {
        String message = null;
        if (canBeTalker && historyEnabled() && random.nextBoolean()) {
            var msgs = target.level().getServer().overworld().getDataStorage()
                    .computeIfAbsent(SavedDataHorror.TYPE).getPlayerMessages();
            if (!msgs.isEmpty()) message = msgs.get(safeRandomRange(msgs.size()));
        }
        return addFakeJoiner(target, name, message, 0);
    }

    static boolean addFakeJoiner(ServerPlayer target, String name, String message, int delay) {
        return addFakeJoiner(target,name,message,delay,0);
    }

    static boolean addFakeJoiner(ServerPlayer target, String name, String message, int delay, int lifetime) {
        if (!PlayerEvents.of(target).canVisit(name)) return false;
        var level = target.level();
        var server = level.getServer();
        var fake = new ServerPlayer(server, level, fakeProfile(server, name), ClientInformation.createDefault());
        fake.connection = target.connection;
        ClientboundPlayerInfoUpdatePacket info;
        try {
            info = ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(fake));
        } finally {
            fake.connection = null;
        }
        target.sendSystemMessage(Component.translatable("multiplayer.player.joined", name).withStyle(ChatFormatting.YELLOW));
        target.connection.send(info);
        PlayerEvents.of(target).visit(fake, message, delay, lifetime);
        return true;
    }

    public static boolean spawnFakePlayer(ServerPlayer target, String name, int radius, boolean hideNameTag) {
        return spawnWatcher(target,name,radius,hideNameTag,null).spawned();
    }

    record WatcherResult(boolean spawned,String message) {
        static WatcherResult failed(String why) { return new WatcherResult(false,why); }
    }

    static WatcherResult spawnWatcher(ServerPlayer target, String name, int radius, boolean hideNameTag,
                                      WatcherReveal.Kind requested) {
        MinecraftServer server = target.level().getServer();
        if (server == null) return WatcherResult.failed("The world is unavailable.");
        ServerLevel level = target.level();
        if (name != null && (name.isBlank() || name.length() > 16))
            return WatcherResult.failed("Use a name of 1 to 16 characters.");
        var site = Watcher.find(target,radius,requested);
        if (site.plan()==null) return WatcherResult.failed(site.reason());
        var appearance = WatcherAppearance.of(server).choose(target,name).orElse(null);
        if (appearance == null) return WatcherResult.failed("No eligible player skin is available.");
        GameProfile profile = appearance.profile();
        // Name-based teams must never hide a real player or another watcher.
        if (hideNameTag) profile = new GameProfile(profile.id(),
                "ns" + profile.id().toString().replace("-", "").substring(0,14), profile.properties());
        ServerPlayer fake = new ServerPlayer(server, level, profile, ClientInformation.createDefault());
        fake.getEntityData().set(PlayerAccessor.getDataPlayerModeCustomisation(), (byte)255);

        BlockPos p = site.plan().start();
        double x = p.getX() + 0.5, y = p.getY(), z = p.getZ() + 0.5;

        // face target
        double dx = target.getX() - x;
        double dy = target.getY() - y;
        double dz = target.getZ() - z;
        double dHoriz = Math.sqrt(dx * dx + dz * dz);

        float xRot = Mth.wrapDegrees((float)(-(Mth.atan2(dy, dHoriz) * 180.0F / Math.PI)));
        float yRot = Mth.wrapDegrees((float)(Mth.atan2(dz, dx) * 180.0F / Math.PI) - 90.0F);

        fake.absSnapTo(x, y, z);
        fake.setXRot(xRot);
        fake.setYRot(yRot);
        fake.setYHeadRot(yRot);

        if (!level.noCollision(fake,fake.getBoundingBox())) return WatcherResult.failed("The hiding spot is occupied.");
        PlayerEvents.of(target).watch(fake,hideNameTag,site.plan());
        showWatcher(target,fake,appearance);
        return new WatcherResult(true,"Watcher spawned. Using "+site.plan().kind().command()+".");
    }

    private static void showWatcher(ServerPlayer target,ServerPlayer fake,WatcherAppearance.Sample appearance) {
        // 26.3 reads connection latency while creating the player-info packet.
        fake.connection = target.connection;
        ClientboundPlayerInfoUpdatePacket info;
        try {
            info = new ClientboundPlayerInfoUpdatePacket(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER, fake);
        } finally {
            fake.connection = null;
        }
        target.connection.send(info);
        target.connection.send(new ClientboundAddEntityPacket(fake.getId(), fake.getUUID(), fake.getX(),fake.getY(),fake.getZ(),
                fake.getXRot(),fake.getYRot(),EntityTypes.PLAYER,0,Vec3.ZERO,fake.getYRot()));

        List<SynchedEntityData.DataValue<?>> values = fake.getEntityData().getNonDefaultValues();
        if (values != null && !values.isEmpty()) {
            target.connection.send(new ClientboundSetEntityDataPacket(fake.getId(), values));
        }

        if (!appearance.gear().isEmpty())
            target.connection.send(new ClientboundSetEquipmentPacket(fake.getId(),appearance.gear()));
        byte headYawPacked = (byte) Mth.floor(fake.getYHeadRot() * 256.0F / 360.0F);
        target.connection.send(new ClientboundRotateHeadPacket(fake, headYawPacked));
    }

    public static void breakTorches(ServerPlayer target, int minRange, int maxRange){
        ServerLevel level = target.level();
        BlockPos playerPos = target.getOnPos();
        List<BlockPos> torches = getTorchesInRadius(target, playerPos, level, minRange, maxRange);
        if(torches.isEmpty())   return;
        BlockPos targetedTorch = torches.get(safeRandomRange(torches.size()));
        var queue = PlayerEvents.of(target).breaking;
        queue.add(targetedTorch);
        List<BlockPos> targetedTorches = getTorchesInRadius(target, targetedTorch, level, 0, 15);
        targetedTorches.forEach(queue::add);
        spawnFakePlayer(target, null, Watcher.SPAWN_RADIUS, true);
    }

    public static void replaceTorches(ServerPlayer target, int minRange, int maxRange){
        ServerLevel level = target.level();
        BlockPos playerPos = target.getOnPos();
        List<BlockPos> torches = getTorchesInRadius(target, playerPos, level, minRange, maxRange);
        if(torches.isEmpty())   return;
        BlockPos targetedTorch = torches.get(safeRandomRange(torches.size()));
        var queue = PlayerEvents.of(target).replacing;
        queue.add(targetedTorch);
        List<BlockPos> targetedTorches = getTorchesInRadius(target, targetedTorch, level, 0, 15);
        targetedTorches.forEach(queue::add);
        spawnFakePlayer(target, null, Watcher.SPAWN_RADIUS, true);
    }

    public static boolean hitPlayerLightning(ServerPlayer target) {
        ServerLevel level = target.level();
        if (!level.canSeeSky(target.blockPosition())) return false;
        CosmeticLightning.show(target);
        return true;
    }

    public static boolean fakeMining(ServerPlayer target) {
        return PlayerEvents.of(target).mining.start(false);
    }

    public static boolean fakeSteps(ServerPlayer target) {
        return Footsteps.start(target, false);
    }

    public static void joinOnBedrock(ServerPlayer target, ServerGamePacketListenerImpl listener) {
        MinecraftServer server = target.level().getServer();
        BlockPos playerPos = new BlockPos(target.getBlockX(), 319, target.getBlockZ());

        server.overworld().setBlockAndUpdate(playerPos, Blocks.BEDROCK.defaultBlockState());
        listener.teleport(playerPos.getX() + 0.5, 320, playerPos.getZ() + 0.5, target.getYRot(), target.getXRot());
    }

    public static boolean placeSmallTrap(ServerPlayer target) {
        MinecraftServer server = target.level().getServer();
        ServerLevel level = target.level();

        StructureTemplateManager manager = server.getStructureTemplateManager();
        Optional<StructureTemplate> optionalTemplate = manager.get(Identifier.fromNamespaceAndPath(MOD_ID, "small_traps/trap_" + safeRandomRange(1, 5)));
        if(optionalTemplate.isEmpty()) return false;
        StructurePlaceSettings settings = new StructurePlaceSettings().setMirror(Mirror.NONE).setFinalizeEntities(true).setIgnoreEntities(false);
        StructureTemplate template = optionalTemplate.get();

        return findPlacement(level, target.blockPosition(), template, settings, 80, target)
                .map(origin -> template.placeInWorld(level, origin, origin, settings, random, 3)).orElse(false);
    }

    public static boolean startFire(ServerPlayer target, int radius) {
        ServerLevel level = target.level();
        Optional<BlockPos> targetPos = findBurnablePos(target, level, radius);
        if(targetPos.isEmpty()) return false;
        BlockPos pos = targetPos.get();
        level.setBlockAndUpdate(pos, BaseFireBlock.getState(level, pos));
        level.playSound(null, pos, SoundEvents.FLINTANDSTEEL_USE, SoundSource.NEUTRAL, 1, 1);
        return true;
    }

    public static boolean joinInDungeon(ServerPlayer target, ServerGamePacketListenerImpl listener) {
        MinecraftServer server = target.level().getServer();
        ServerLevel level = target.level();
        StructureTemplateManager manager = server.getStructureTemplateManager();
        Optional<StructureTemplate> optionalTemplate = manager.get(Identifier.fromNamespaceAndPath(MOD_ID, "rejoin_dungeon"));
        if(optionalTemplate.isEmpty()) return false;
        StructurePlaceSettings settings = new StructurePlaceSettings().setMirror(Mirror.NONE).setFinalizeEntities(true).setIgnoreEntities(false);
        StructureTemplate template = optionalTemplate.get();

        return findPlacementRejoinDungeon(level, target.blockPosition(), template, settings, 80, target)
                .map(origin -> {
                    if (!template.placeInWorld(level, origin, origin, settings, random, 3)) return false;
                    listener.teleport(origin.getX() + 2.5, -58, origin.getZ() + 2.5, target.getYRot(), target.getXRot());
                    return true;
                }).orElse(false);
    }

    public static int removeLeaves(ServerPlayer target, int maxRadius, int minRadius) {
        int removed = 0;
        ServerLevel level = target.level();
        BlockPos playerPos = target.getOnPos();

        BlockPos aMax = playerPos.offset(-maxRadius, -maxRadius, -maxRadius);
        BlockPos bMax = playerPos.offset(maxRadius, maxRadius, maxRadius);
        Iterable<BlockPos> allBlocksInRadius = BlockPos.betweenClosed(aMax, bMax);

        for(BlockPos pos : allBlocksInRadius) {
            if(pos.closerToCenterThan(Vec3.atCenterOf(playerPos), minRadius)) continue;
            if (!(level.getBlockState(pos).getBlock() instanceof LeavesBlock)) continue;
            BlockState state = level.getBlockState(pos);
            if(state.getValue(LeavesBlock.PERSISTENT)) continue;
            if (level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState())) removed++;
        }
        return removed;
    }

    static Optional<BlockPos> placeManualDecoration(ServerPlayer p, boolean sign, String name) {
        ServerLevel level = p.level();
        BlockPos center = p.blockPosition().relative(p.getDirection(), 4);
        for (BlockPos candidate : BlockPos.withinBoxByManhattanDistance(center, 3, 2, 3)) {
            BlockPos pos = candidate.immutable();
            if (pos.distSqr(p.blockPosition()) < 4 || !level.isEmptyBlock(pos)
                    || !level.getBlockState(pos.below()).isFaceSturdy(level,pos.below(),Direction.UP)) continue;
            int rotation = Math.floorMod(Math.round(p.getYRot() / 22.5f) + 8, 16);
            if (sign ? setSign(level,pos,rotation) : setHead(level,pos,name,rotation)) return Optional.of(pos);
        }
        return Optional.empty();
    }

    public static boolean placeSign(ServerPlayer target, int maxRadius, int minRadius) {
        ServerLevel level = target.level();
        BlockPos playerPos = target.getOnPos();

        BlockPos aMax = playerPos.offset(-maxRadius, -maxRadius, -maxRadius);
        BlockPos bMax = playerPos.offset(maxRadius, maxRadius, maxRadius);
        Iterable<BlockPos> allBlocksInRadius = BlockPos.betweenClosed(aMax, bMax);
        List<BlockPos> candidates = new ArrayList<>();

        for (BlockPos pos : allBlocksInRadius) {
            if(pos.closerToCenterThan(Vec3.atCenterOf(playerPos), minRadius)) continue;
            if (!level.isEmptyBlock(pos)) continue;
            if (!level.getFluidState(pos).isEmpty()) continue;
            if (!level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)) continue;
            if (canSeeBlock(target, pos)) continue;
            candidates.add(pos.immutable());
        }

        if(candidates.isEmpty()) return false;

        BlockPos finalPos = candidates.get(safeRandomRange(candidates.size()));
        return setSign(level,finalPos,safeRandomRange(16));
    }

    private static boolean setSign(ServerLevel level, BlockPos finalPos, int rotation) {
        if (!level.setBlockAndUpdate(finalPos, Blocks.OAK_SIGN.defaultBlockState().setValue(StandingSignBlock.ROTATION, rotation))) return false;
        if (level.getBlockEntity(finalPos) instanceof SignBlockEntity sign) {
            if (random_signs_texts.isEmpty()) return false;
            String[] lines = random_signs_texts.get(safeRandomRange(random_signs_texts.size())).split("\\r?\\n");
            if (lines.length < 4) {
                int originalLength = lines.length;
                lines = Arrays.copyOf(lines, 4);
                Arrays.fill(lines, originalLength, 4, "");
            }
            SignText text = sign.getText(SignTextSlot.FRONT).asMutable()
                    .setLine(0, Component.literal(lines[0]))
                    .setLine(1, Component.literal(lines[1]))
                    .setLine(2, Component.literal(lines[2]))
                    .setLine(3, Component.literal(lines[3])).asImmutable();

            sign.setText(text, SignTextSlot.FRONT);
            sign.setChanged();
            level.sendBlockUpdated(finalPos, sign.getBlockState(), sign.getBlockState(), 3);
        }

        return true;
    }

    public static boolean placeHead(ServerPlayer target, String name, int maxRadius, int minRadius) {
        ServerLevel level = target.level();
        BlockPos playerPos = target.getOnPos();

        BlockPos aMax = playerPos.offset(-maxRadius, -maxRadius, -maxRadius);
        BlockPos bMax = playerPos.offset(maxRadius, maxRadius, maxRadius);
        Iterable<BlockPos> allBlocksInRadius = BlockPos.betweenClosed(aMax, bMax);
        List<BlockPos> candidates = new ArrayList<>();

        for (BlockPos pos : allBlocksInRadius) {
            if(pos.closerToCenterThan(Vec3.atCenterOf(playerPos), minRadius)) continue;
            if (!level.isEmptyBlock(pos)) continue;
            if (!level.getFluidState(pos).isEmpty()) continue;
            if (!level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)) continue;
            if (canSeeBlock(target, pos)) continue;
            candidates.add(pos.immutable());
        }

        if(candidates.isEmpty()) return false;

        BlockPos finalPos = candidates.get(safeRandomRange(candidates.size()));
        return setHead(level,finalPos,name,safeRandomRange(16));
    }

    private static boolean setHead(ServerLevel level, BlockPos finalPos, String name, int rotation) {
        if (!level.setBlockAndUpdate(finalPos, Blocks.PLAYER_HEAD.defaultBlockState().setValue(SkullBlock.ROTATION, rotation))) return false;

        if (level.getBlockEntity(finalPos) instanceof SkullBlockEntity head) {
            var stack = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.PLAYER_HEAD);
            stack.set(net.minecraft.core.component.DataComponents.PROFILE,
                    net.minecraft.world.item.component.ResolvableProfile.createUnresolved(name));
            head.applyComponentsFromItemStack(stack);
            head.setChanged();
        }

        return true;
    }

    public static boolean playScarySound(ServerPlayer target, int radius) {
        List<String> soundNamesList = ServersideHorrorConfig.scary_sound_list;
        if (soundNamesList.isEmpty())
            return false;
        String soundName = soundNamesList.get(safeRandomRange(soundNamesList.size()));
        var id = Identifier.tryParse(soundName);
        if (id == null) return false;
        SoundEvent scarySound = BuiltInRegistries.SOUND_EVENT.getValue(id);
        if (scarySound == null) return false;
        // https://stackoverflow.com/questions/27976857/how-do-i-get-a-random-number-with-a-negative-number-in-range
        int randomX = safeRandomRange(radius + radius) - radius;
        int randomY = safeRandomRange(radius + radius) - radius;
        int randomZ = safeRandomRange(radius + radius) - radius;
        BlockPos soundPos = target.getOnPos().offset(randomX, randomY, randomZ);
        PlayerEvents.sound(target, soundPos, scarySound, SoundSource.AMBIENT, 1f, 1f);
        return true;
    }

    // ------HELPER METHODS------

    // teams go by name so a real player with the same name would keep a hidden nametag forever
    public static void removeFromNoTags(Scoreboard scoreboard, String name){
        PlayerTeam team = scoreboard.getPlayersTeam(name);
        if(team != null && team.getName().equals("ns_hidden") && team.getNameTagVisibility() == Team.Visibility.NEVER)
            scoreboard.removePlayerFromTeam(name);
    }

    public static boolean chanceOneIn(int denominator){
        if(denominator <= 0) return false;
        return safeRandomRange(denominator) == 0;
    }

    public static boolean isGracePeriodUp(ServerLevel level) {
        return level.getLevelData().getGameTime() > grace_period * 24000L;
    }

    public static boolean canSeeBlock(ServerPlayer player, BlockPos pos) {
        ServerLevel world = player.level();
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

    public static List<String> getSeenPlayers(MinecraftServer server) {

        return seenProfiles(server).stream().map(net.minecraft.server.players.NameAndId::name)
                .collect(Collectors.toCollection(ArrayList::new));
    }

    public static void rememberSkin(ServerPlayer player) {
        WatcherAppearance.of(player.level().getServer()).remember(player.getGameProfile());
    }

    static List<net.minecraft.server.players.NameAndId> seenProfiles(MinecraftServer server) {
        var names = new ArrayList<net.minecraft.server.players.NameAndId>();
        Path playerData = server.getWorldPath(LevelResource.PLAYER_DATA_DIR);
        if (!Files.isDirectory(playerData)) return names;

        var cache = server.services().nameToIdCache();
        Set<UUID> uuids = new HashSet<>();

        try (Stream<Path> paths = Files.list(playerData)) {
            uuids =  paths
                    .filter(p -> p.getFileName().toString().endsWith(".dat"))
                    .map(p -> p.getFileName().toString().replace(".dat", ""))
                    .map(uuidStr -> {
                        try { return UUID.fromString(uuidStr); }
                        catch (IllegalArgumentException e) { return null; }
                    })
                    .filter(Objects::nonNull)
                    .collect(Collectors.toUnmodifiableSet());
        }
        catch (IOException e){
            Constants.LOG.info(e.toString());
        }

        for(UUID uuid : uuids){
            var opt = cache.get(uuid);
            opt.ifPresent(names::add);
        }

        return names;
    }

    // Resolve optional textures off the server tick thread. Never borrow a real UUID.
    private static final Map<String, java.util.concurrent.CompletableFuture<Optional<GameProfile>>> skins =
            new LinkedHashMap<>(64, 0.75f, true) {
                protected boolean removeEldestEntry(Map.Entry<String, java.util.concurrent.CompletableFuture<Optional<GameProfile>>> e) {
                    return size() > 128;
                }
            };

    static GameProfile fakeProfile(MinecraftServer server, String name) {
        UUID id = UUID.randomUUID();
        ServerPlayer online = server.getPlayerList().getPlayerByName(name);
        if (online != null) return new GameProfile(WatcherAppearance.visualId(online.getUUID()), name, online.getGameProfile().properties());
        var past = WatcherAppearance.of(server).known(name);
        if (past.isPresent()) return new GameProfile(WatcherAppearance.visualId(past.get().id()), name, past.get().properties());
        if (!name.matches("[A-Za-z0-9_]{1,16}")) return new GameProfile(id, name);
        var cached = skins.computeIfAbsent(name, key -> java.util.concurrent.CompletableFuture
                .supplyAsync(() -> server.services().profileResolver().fetchByName(key))
                .exceptionally(error -> Optional.empty())).getNow(Optional.empty());
        return cached.map(found -> new GameProfile(id, name, found.properties())).orElseGet(() -> new GameProfile(id, name));
    }

    public static List<BlockPos> getTorchesInRadius(ServerPlayer player, BlockPos centre, ServerLevel level, int minRange, int maxRange){
        List<BlockPos> torches = new ArrayList<>();
        BlockPos aMax = centre.offset(-maxRange, -maxRange, -maxRange);
        BlockPos bMax = centre.offset( maxRange,  maxRange,  maxRange);

        Iterable<BlockPos> allBlocksInRange = BlockPos.betweenClosed(aMax, bMax);
        for(BlockPos pos : allBlocksInRange){
            if((level.getBlockState(pos).is(Blocks.TORCH) || level.getBlockState(pos).is(Blocks.WALL_TORCH)) &&
                    !pos.closerThan(new Vec3i(centre.getX(), centre.getY(), centre.getZ()), minRange) && !canSeeBlock(player, pos)){
                torches.add(pos.immutable());
            }
        }

        return torches;
    }

    static Optional<BlockPos> findPlacement(ServerLevel level, BlockPos around, StructureTemplate template, StructurePlaceSettings settings, int radiusBlocks, ServerPlayer player) {
        BoundingBox boxAtZero = template.getBoundingBox(settings, BlockPos.ZERO);
        int sizeX = boxAtZero.getXSpan();
        int sizeY = boxAtZero.getYSpan();
        int sizeZ = boxAtZero.getZSpan();

        ChunkSource chunkSource = level.getChunkSource();

        // looking for a valid position from the furthest position spiraling inwards
        for (int r = radiusBlocks; r >= 0; r--) {
            for (int dx = -r; dx <= r; dx++) {
                int dzRing1 = r;
                int dzRing2 = -r;
                if (tryCandidate(level, chunkSource, around.getX() + dx, around.getZ() + dzRing1, sizeX, sizeZ, sizeY, player).isPresent()) {
                    return tryCandidate(level, chunkSource, around.getX() + dx, around.getZ() + dzRing1, sizeX, sizeZ, sizeY, player);
                }
                if (tryCandidate(level, chunkSource, around.getX() + dx, around.getZ() + dzRing2, sizeX, sizeZ, sizeY, player).isPresent()) {
                    return tryCandidate(level, chunkSource, around.getX() + dx, around.getZ() + dzRing2, sizeX, sizeZ, sizeY, player);
                }
            }
            for (int dz = -r + 1; dz <= r - 1; dz++) {
                int dxRing1 = r;
                int dxRing2 = -r;
                if (tryCandidate(level, chunkSource, around.getX() + dxRing1, around.getZ() + dz, sizeX, sizeZ, sizeY, player).isPresent()) {
                    return tryCandidate(level, chunkSource, around.getX() + dxRing1, around.getZ() + dz, sizeX, sizeZ, sizeY, player);
                }
                if (tryCandidate(level, chunkSource, around.getX() + dxRing2, around.getZ() + dz, sizeX, sizeZ, sizeY, player).isPresent()) {
                    return tryCandidate(level, chunkSource, around.getX() + dxRing2, around.getZ() + dz, sizeX, sizeZ, sizeY, player);
                }
            }
        }

        return Optional.empty();
    }

    private static Optional<BlockPos> tryCandidate(ServerLevel level, ChunkSource chunkSource, int cornerX, int cornerZ, int sizeX, int sizeZ, int sizeY, ServerPlayer player) {
        // Ensure chunks are already generated
        int minChunkX = (cornerX) >> 4;
        int minChunkZ = (cornerZ) >> 4;
        int maxChunkX = (cornerX + sizeX - 1) >> 4;
        int maxChunkZ = (cornerZ + sizeZ - 1) >> 4;
        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                ChunkAccess chk = chunkSource.getChunkNow(cx, cz);
                if (chk == null) return Optional.empty();
            }
        }

        Integer flatGroundY = null;
        for (int x = 0; x < sizeX; x++) {
            for (int z = 0; z < sizeZ; z++) {
                int worldX = cornerX + x;
                int worldZ = cornerZ + z;
                int topY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, worldX, worldZ) - 1;
                if (flatGroundY == null) {
                    flatGroundY = topY;
                } else if (topY != flatGroundY) {
                    return Optional.empty();
                }
            }
        }
        if (flatGroundY == null) return Optional.empty();

        int originY = flatGroundY + 1;
        BlockPos origin = new BlockPos(cornerX, originY, cornerZ);

        if(player != null && (canSeeBlock(player, origin) || canSeeBlock(player, origin.above())))
            return Optional.empty();

        for (int x = 0; x < sizeX; x++) {
            for (int z = 0; z < sizeZ; z++) {
                BlockPos supportPos = new BlockPos(cornerX + x, flatGroundY, cornerZ + z);
                BlockState support = level.getBlockState(supportPos);
                if (support.isAir() || !support.isFaceSturdy(level, supportPos, Direction.UP)) {
                    return Optional.empty();
                }
            }
        }

        for (int x = 0; x < sizeX; x++) {
            for (int y = 0; y < sizeY; y++) {
                for (int z = 0; z < sizeZ; z++) {
                    BlockPos p = new BlockPos(cornerX + x, originY + y, cornerZ + z);
                    if (!level.isInWorldBounds(p)) return Optional.empty();
                    if (!level.getBlockState(p).isAir()) return Optional.empty();
                }
            }
        }

        return Optional.of(origin);
    }

    private static Optional<BlockPos> findPlacementRejoinDungeon(ServerLevel level, BlockPos around, StructureTemplate template, StructurePlaceSettings settings, int radiusBlocks, ServerPlayer player) {
        BoundingBox boxAtZero = template.getBoundingBox(settings, BlockPos.ZERO);
        int sizeX = boxAtZero.getXSpan();
        int sizeY = boxAtZero.getYSpan();
        int sizeZ = boxAtZero.getZSpan();

        // looking for a valid position from the closest position spiraling outwards
        for (int r = 0; r <= radiusBlocks; r++) {
            for (int dx = -r; dx <= r; dx++) {
                int dzRing1 = r;
                int dzRing2 = -r;
                if (tryCandidateRejoinDungeon(level, around.getX() + dx, around.getZ() + dzRing1, sizeX, sizeZ, sizeY).isPresent()) {
                    return tryCandidateRejoinDungeon(level, around.getX() + dx, around.getZ() + dzRing1, sizeX, sizeZ, sizeY);
                }
                if (tryCandidateRejoinDungeon(level, around.getX() + dx, around.getZ() + dzRing2, sizeX, sizeZ, sizeY).isPresent()) {
                    return tryCandidateRejoinDungeon(level, around.getX() + dx, around.getZ() + dzRing2, sizeX, sizeZ, sizeY);
                }
            }
            for (int dz = -r + 1; dz <= r - 1; dz++) {
                int dxRing1 = r;
                int dxRing2 = -r;
                if (tryCandidateRejoinDungeon(level, around.getX() + dxRing1, around.getZ() + dz, sizeX, sizeZ, sizeY).isPresent()) {
                    return tryCandidateRejoinDungeon(level, around.getX() + dxRing1, around.getZ() + dz, sizeX, sizeZ, sizeY);
                }
                if (tryCandidateRejoinDungeon(level, around.getX() + dxRing2, around.getZ() + dz, sizeX, sizeZ, sizeY).isPresent()) {
                    return tryCandidateRejoinDungeon(level, around.getX() + dxRing2, around.getZ() + dz, sizeX, sizeZ, sizeY);
                }
            }
        }

        return Optional.empty();
    }

    private static Optional<BlockPos> tryCandidateRejoinDungeon(ServerLevel level, int cornerX, int cornerZ, int sizeX, int sizeZ, int sizeY) {
        int originY = -59;
        BlockPos origin = new BlockPos(cornerX, originY, cornerZ);

        // is fully encased in deep slate
        for (int x = 0; x < sizeX; x++) {
            for (int y = 0; y < sizeY; y++) {
                for (int z = 0; z < sizeZ; z++) {
                    BlockPos p = new BlockPos(cornerX + x, originY + y, cornerZ + z);
                    if (!level.isInWorldBounds(p)) return Optional.empty();
                    if (!level.getBlockState(p).is(Blocks.DEEPSLATE)) return Optional.empty();
                }
            }
        }

        return Optional.of(origin);
    }

    private static Optional<BlockPos> findBurnablePos(ServerPlayer target, ServerLevel level, int radius){
        List<BlockPos> valid = new ArrayList<>();

        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    BlockPos candidate = target.getOnPos().offset(dx, dy, dz);
                    BlockState state = level.getBlockState(candidate);
                    if(!state.isAir()) continue;
                    if(!hasFlammableNeighbours(level, candidate)) continue;
                    if(canSeeBlock(target, candidate)) continue;

                    valid.add(candidate);
                }
            }
        }

        if (valid.isEmpty()) return Optional.empty();
        return Optional.of(valid.get(safeRandomRange(valid.size())));
    }

    private static boolean hasFlammableNeighbours(LevelReader level, BlockPos pos) {
        for(Direction direction : Direction.values()) {
            if (isFlammable(level, pos.relative(direction))) {
                return true;
            }
        }

        return false;
    }

    private static boolean isFlammable(LevelReader level, BlockPos pos) {
        return (pos.getY() < level.getMinY() || pos.getY() > level.getMaxY() || level.hasChunkAt(pos)) && level.getBlockState(pos).ignitedByLava();
    }

    public static int safeRandomRange(int min, int max) {
        if (min >= max) return 0;
        return random.nextInt(min, max);
    }

    public static int safeRandomRange(int max) {
        if (0 >= max) return 0;
        return random.nextInt(max);
    }
}
