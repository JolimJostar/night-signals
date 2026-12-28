package com.mars.serversidehorror;

import com.mars.serversidehorror.mixin.PlayerAccessor;
import com.mojang.authlib.GameProfile;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.core.particles.DustParticleOptions;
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
import net.minecraft.world.entity.LightningBolt;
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
    public static Map<ServerPlayer, Integer> FAKE_PLAYERS = new HashMap<>();
    public static Map<ServerPlayer, Integer> FAKE_JOINERS = new HashMap<>();
    public static Map<ServerPlayer, Object[]> FAKE_JOINERS_TALKERS = new HashMap<>();
    public static List<ServerPlayer> TO_BE_JUMP_SCARED = new ArrayList<>();
    public static Map<BlockPos, ServerPlayer> TORCHES_TO_BE_BROKEN = new HashMap<>();
    public static Map<BlockPos, ServerPlayer> TORCHES_TO_BE_REPLACED = new HashMap<>();
    public static List<ServerPlayer> TO_BE_HIT_BY_LIGHTNING = new ArrayList<>();
    public static Map<BlockPos, ServerPlayer> BLOCKS_TO_BE_MINED_FAKE = new LinkedHashMap<>();
    public static Map<BlockPos, ServerPlayer> BLOCKS_TO_BE_STEPPED_ON_FAKE = new LinkedHashMap<>();
    public static volatile ServerLevel currentLevel;

    public static RandomSource random = RandomSource.create();

    public static void init() {
        ConfigFile.load(net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("serversidehorror.json"));
    }

    // ------EVENTS------

    public static void particleJumpScare(ServerPlayer target){
        ServerLevel level = target.level();

        Vec3 eyePos = target.getEyePosition(1.0F);
        Vec3 forward = target.getLookAngle().normalize();
        Vec3 right = forward.cross(new Vec3(0, 1, 0)).normalize();
        Vec3 up = right.cross(forward).normalize();

        float spacing = 0.15f;
        double distance = 1.1;
        float width = 7 * spacing * 0.5f;
        float height = 7 * spacing * 0.5f;
        Vec3 basePos = eyePos.add(forward.scale(distance));

        // Original luminous split-mask pattern. No player skin artwork is embedded.
        String[] mask = {"..####..", ".######.", "##.##.##", "#WW##WW#", ".######.", ".##..##.", "..#..#..", "...##..."};

        level.playSound(null, target.getOnPos(), SoundEvents.AMBIENT_CAVE.value(), SoundSource.AMBIENT, 1f, 1f);

        // Group identical particles into one vanilla packet per mask cell.
        for (int y = 0; y < mask.length; y++) {
            for (int x = 0; x < mask[y].length(); x++) {
                char cell = mask[y].charAt(x);
                if (cell == '.') continue;
                var dust = new DustParticleOptions(cell == 'W' ? 0xFFFFFF : 0x142936, 1);
                Vec3 pos = basePos.add(right.scale(x * spacing - width)).add(up.scale(height - y * spacing));
                level.sendParticles(target, dust, false, false, pos.x, pos.y, pos.z,
                        cell == 'W' ? 100 : 50, 0, 0, 0, 0);
            }
        }
    }

    // Do not record real players' messages or reuse older history by default.
    public static boolean historyEnabled() {
        return "false".equalsIgnoreCase(System.getProperty("nightsignals.disableChatHistory", "true"));
    }

    private static ServerPlayer newVisitor(MinecraftServer server, String name) {
        if (server == null || name == null || name.isBlank() || name.length() > 16) return null;
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        if (players.isEmpty()) return null;
        var fake = new ServerPlayer(server, server.overworld(), fakeProfile(server, name), ClientInformation.createDefault());
        fake.connection = players.getFirst().connection;
        ClientboundPlayerInfoUpdatePacket info;
        try {
            info = ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(fake));
        } finally {
            fake.connection = null;
        }
        server.getPlayerList().broadcastSystemMessage(
                Component.translatable("multiplayer.player.joined", name).withStyle(ChatFormatting.YELLOW), false);
        server.getPlayerList().broadcastAll(info);
        FAKE_JOINERS.put(fake, safeRandomRange(600, 60000));
        return fake;
    }

    public static boolean addFakeJoiner(MinecraftServer server, String name, boolean canBeTalker) {
        var fake = newVisitor(server, name);
        if (fake == null) return false;
        if (canBeTalker && historyEnabled() && random.nextBoolean()) {
            var msgs = server.overworld().getDataStorage().computeIfAbsent(SavedDataHorror.TYPE).getPlayerMessages();
            if (!msgs.isEmpty()) {
                String msg = msgs.get(safeRandomRange(msgs.size()));
                int when = safeRandomRange(1, FAKE_JOINERS.get(fake));
                FAKE_JOINERS_TALKERS.put(fake, new Object[]{msg, when});
            }
        }
        return true;
    }

    public static boolean addFakeJoiner(MinecraftServer server, String name, String msg) {
        return addFakeJoiner(server, name, msg, 0);
    }

    static boolean addFakeJoiner(MinecraftServer server, String name, String msg, int delay) {
        var fake = newVisitor(server, name);
        if (fake == null) return false;
        int when = delay > 0 ? delay : safeRandomRange(1, FAKE_JOINERS.get(fake));
        FAKE_JOINERS_TALKERS.put(fake, new Object[]{msg, when});
        return true;
    }

    public static void fakeJoinerLeave(MinecraftServer server, ServerPlayer fake) {
        Component leftMsg = Component.translatable("multiplayer.player.left", fake.getName());
        server.getPlayerList().broadcastSystemMessage(leftMsg.copy().withStyle(ChatFormatting.YELLOW), false);

        ClientboundPlayerInfoRemovePacket removeInfo = new ClientboundPlayerInfoRemovePacket(List.of(fake.getUUID()));
        server.getPlayerList().broadcastAll(removeInfo);
    }

    public static void spawnFakePlayer(ServerPlayer target, String name, int radius, boolean hideNameTag) {
        spawnFakePlayer(target, name, radius, hideNameTag, false);
    }

    static void spawnFakePlayer(ServerPlayer target, String name, int radius, boolean hideNameTag, boolean manual) {

        MinecraftServer server = target.level().getServer();
        if (server == null) return;

        ServerLevel level = target.level();
        if (name == null || name.isBlank() || name.length() > 16) return;
        GameProfile profile = fakeProfile(server, name);
        ServerPlayer fake = new ServerPlayer(server, level, profile, ClientInformation.createDefault());
        fake.getEntityData().set(PlayerAccessor.getDataPlayerModeCustomisation(), (byte)255);

        // hide nametag
        if (hideNameTag) {
            Scoreboard scoreboard = level.getScoreboard();
            PlayerTeam hideTagTeam = scoreboard.getPlayerTeam("ns_hidden");
            if (hideTagTeam == null) {
                hideTagTeam = scoreboard.addPlayerTeam("ns_hidden");
                hideTagTeam.setNameTagVisibility(Team.Visibility.NEVER);
            }
            if (scoreboard.getPlayersTeam(name) == null && server.getPlayerList().getPlayerByName(name) == null)
                scoreboard.addPlayerToTeam(name, hideTagTeam);
        }
        else {
            removeFromNoTags(level.getScoreboard(), name);
        }

        // pick spawn
        Optional<BlockPos> spawnOpt = findValidSpawnPos(level, fake, target, radius, true, manual);
        if (spawnOpt.isEmpty()) {
            if (hideNameTag) removeFromNoTags(level.getScoreboard(), name);
            return;
        }
        BlockPos p = spawnOpt.get();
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

        // 26.3 reads connection latency while creating the player-info packet.
        fake.connection = target.connection;
        ClientboundPlayerInfoUpdatePacket info;
        try {
            info = new ClientboundPlayerInfoUpdatePacket(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER, fake);
        } finally {
            fake.connection = null;
        }
        server.getPlayerList().broadcastAll(info, level.dimension());
        server.getPlayerList().broadcastAll(new ClientboundAddEntityPacket(fake.getId(), fake.getUUID(), x, y, z,
                xRot, yRot, EntityTypes.PLAYER, 0, Vec3.ZERO, yRot), level.dimension());

        List<SynchedEntityData.DataValue<?>> values = fake.getEntityData().getNonDefaultValues();
        if (values != null && !values.isEmpty()) {
            server.getPlayerList().broadcastAll(new ClientboundSetEntityDataPacket(fake.getId(), values), level.dimension());
        }

        byte headYawPacked = (byte) Mth.floor(fake.getYHeadRot() * 256.0F / 360.0F);
        server.getPlayerList().broadcastAll(new ClientboundRotateHeadPacket(fake, headYawPacked), level.dimension());

        FAKE_PLAYERS.put(fake, 24000);
    }

    public static void removeFakePlayer(MinecraftServer server, ServerPlayer fake) {
        ClientboundPlayerInfoRemovePacket removeInfo = new ClientboundPlayerInfoRemovePacket(List.of(fake.getUUID()));
        ClientboundRemoveEntitiesPacket removeEntity = new ClientboundRemoveEntitiesPacket(fake.getId());
        removeFromNoTags(server.getScoreboard(), fake.getScoreboardName());
        server.getPlayerList().broadcastAll(removeEntity);
        server.getPlayerList().broadcastAll(removeInfo);
    }

    public static void breakTorches(ServerPlayer target, int minRange, int maxRange){
        ServerLevel level = target.level();
        BlockPos playerPos = target.getOnPos();
        List<BlockPos> torches = getTorchesInRadius(target, playerPos, level, minRange, maxRange);
        if(torches.isEmpty())   return;
        BlockPos targetedTorch = torches.get(safeRandomRange(torches.size()));
        TORCHES_TO_BE_BROKEN.put(targetedTorch,target);
        List<BlockPos> targetedTorches = getTorchesInRadius(target, targetedTorch, level, 0, 15);
        targetedTorches.forEach(pos -> TORCHES_TO_BE_BROKEN.put(pos, target));
        spawnFakePlayer(target, "MarsThePlanet_", 20, true);
    }

    public static void replaceTorches(ServerPlayer target, int minRange, int maxRange){
        ServerLevel level = target.level();
        BlockPos playerPos = target.getOnPos();
        List<BlockPos> torches = getTorchesInRadius(target, playerPos, level, minRange, maxRange);
        if(torches.isEmpty())   return;
        BlockPos targetedTorch = torches.get(safeRandomRange(torches.size()));
        TORCHES_TO_BE_REPLACED.put(targetedTorch,target);
        List<BlockPos> targetedTorches = getTorchesInRadius(target, targetedTorch, level, 0, 15);
        targetedTorches.forEach(pos -> TORCHES_TO_BE_REPLACED.put(pos, target));
        spawnFakePlayer(target, "MarsThePlanet_", 20, true);
    }

    public static boolean hitPlayerLightning(ServerPlayer target) {
        ServerLevel level = target.level();
        if(!level.canSeeSky(target.blockPosition())) return false;
        LightningBolt lightningbolt = EntityTypes.LIGHTNING_BOLT.create(level, net.minecraft.world.entity.EntitySpawnReason.TRIGGERED);
        lightningbolt.snapTo(Vec3.atBottomCenterOf(target.blockPosition()));
        level.addFreshEntity(lightningbolt);
        spawnFakePlayer(target, "MarsThePlanet_", 20, true);
        return true;
    }

    public static void fakeMining(ServerPlayer target) {
        ServerLevel level = target.level();

        List<BlockPos> validPos = new ArrayList<>();
        int radius = 10;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    BlockPos candidate = target.getOnPos().offset(dx, dy, dz);
                    if(level.isEmptyBlock(candidate)) continue;
                    if(level.isEmptyBlock(candidate.above())) continue;
                    if(level.isEmptyBlock(candidate.below())) continue;
                    if(level.isEmptyBlock(candidate.west())) continue;
                    if(level.isEmptyBlock(candidate.east())) continue;
                    if(level.isEmptyBlock(candidate.north())) continue;
                    if(level.isEmptyBlock(candidate.south())) continue;
                    if(candidate.distToCenterSqr(target.getX(), target.getY(), target.getZ()) < 11) continue;
                    validPos.add(candidate);
                }
            }
        }
        if(validPos.isEmpty())  return;
        Direction dir = Direction.Plane.HORIZONTAL.getRandomDirection(random);
        BlockPos.MutableBlockPos pos = validPos.get(safeRandomRange(validPos.size())).mutable();
        for (int i = 0; i < safeRandomRange(10); i++) {
            pos.move(dir);
            BLOCKS_TO_BE_MINED_FAKE.put(pos.immutable(), target);
            BLOCKS_TO_BE_MINED_FAKE.put(pos.above().immutable(), target);
        }
    }

    public static void fakeSteps(ServerPlayer target) {
        ServerLevel level = target.level();

        List<BlockPos> validPos = new ArrayList<>();
        int radius = 10;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    BlockPos candidate = target.getOnPos().offset(dx, dy, dz);
                    if(!level.isEmptyBlock(candidate)) continue;
                    if(!level.isEmptyBlock(candidate.above())) continue;
                    if(level.isEmptyBlock(candidate.below())) continue;
                    if(candidate.distToCenterSqr(target.getX(), target.getY(), target.getZ()) < 4) continue;
                    validPos.add(candidate);
                }
            }
        }
        if(validPos.isEmpty())  return;
        Direction dir = Direction.Plane.HORIZONTAL.getRandomDirection(random);
        BlockPos.MutableBlockPos pos = validPos.get(safeRandomRange(validPos.size())).mutable();
        for (int i = 0; i < safeRandomRange(20); i++) {
            pos.move(dir);
            BlockPos floor = pos.below();
            if (!level.isEmptyBlock(pos) || !level.isEmptyBlock(pos.above()) || level.isEmptyBlock(floor)) break;
            BLOCKS_TO_BE_STEPPED_ON_FAKE.put(floor, target);
        }
    }

    public static void joinOnBedrock(ServerPlayer target, ServerGamePacketListenerImpl listener) {
        MinecraftServer server = target.level().getServer();
        BlockPos playerPos = new BlockPos(target.getBlockX(), 319, target.getBlockZ());

        server.overworld().setBlockAndUpdate(playerPos, Blocks.BEDROCK.defaultBlockState());
        listener.teleport(playerPos.getX() + 0.5, 320, playerPos.getZ() + 0.5, target.getYRot(), target.getXRot());
    }

    public static void placeSmallTrap(ServerPlayer target) {
        MinecraftServer server = target.level().getServer();
        ServerLevel level = target.level();

        StructureTemplateManager manager = server.getStructureTemplateManager();
        Optional<StructureTemplate> optionalTemplate = manager.get(Identifier.fromNamespaceAndPath(MOD_ID, "small_traps/trap_" + safeRandomRange(1, 5)));
        if(optionalTemplate.isEmpty()) return;
        StructurePlaceSettings settings = new StructurePlaceSettings().setMirror(Mirror.NONE).setFinalizeEntities(true).setIgnoreEntities(false);
        StructureTemplate template = optionalTemplate.get();

        findPlacement(level, target.blockPosition(), template, settings, 80, target)
                .ifPresent(origin -> template.placeInWorld(level, origin, origin, settings, random, 3));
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
        ServerLevel level = target.level();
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
        level.playSound(null, soundPos, scarySound, SoundSource.AMBIENT, 1f, 1f);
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

        List<String> names = new ArrayList<>();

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
            opt.ifPresent(entry -> names.add(entry.name()));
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

    private static GameProfile fakeProfile(MinecraftServer server, String name) {
        UUID id = UUID.randomUUID();
        ServerPlayer online = server.getPlayerList().getPlayerByName(name);
        if (online != null) return new GameProfile(id, name, online.getGameProfile().properties());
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

    private static Optional<BlockPos> findValidSpawnPos(ServerLevel level, ServerPlayer fake, ServerPlayer target, int radius, boolean lineOfSight, boolean manual) {
        List<BlockPos> valid = new ArrayList<>();

        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    BlockPos candidate = target.getOnPos().offset(dx, dy, dz);
                    if(!level.isEmptyBlock(candidate)) continue;
                    if(!level.isEmptyBlock(candidate.above())) continue;
                    if(!level.getBlockState(candidate.below()).canOcclude()) continue;
                    if(target.getOnPos().equals(candidate)) continue;
                    if(target.getOnPos().east().equals(candidate)) continue;
                    if(target.getOnPos().north().equals(candidate)) continue;
                    if(target.getOnPos().south().equals(candidate)) continue;
                    if(target.getOnPos().west().equals(candidate)) continue;
                    fake.setPos(candidate.getX(), candidate.getY(), candidate.getZ());
                    if(lineOfSight != fake.hasLineOfSight(target)) continue;

                    valid.add(candidate);
                }
            }
        }

        if (valid.isEmpty()) return Optional.empty();
        if (manual) {
            // Prefer the edge of the player's forward view at a useful distance.
            Vec3 dir = target.getLookAngle();
            Vec3 eyes = target.getEyePosition();
            return valid.stream().min(Comparator.comparingDouble(pos -> {
                Vec3 delta = Vec3.atCenterOf(pos).add(0, 1, 0).subtract(eyes);
                return Math.abs(10 - delta.length()) + 24 * Math.abs(0.87 - delta.normalize().dot(dir));
            }));
        }
        // picks a random one from the valid spots
        return Optional.of(valid.get(safeRandomRange(valid.size())));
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
