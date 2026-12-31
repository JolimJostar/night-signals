package com.mars.serversidehorror;

import com.mars.serversidehorror.mixin.PlayerAccessor;
import com.mars.serversidehorror.mixin.PlayerSaveAccessor;
import com.mojang.authlib.GameProfile;
import com.mojang.datafixers.util.Pair;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.world.entity.monster.Monster;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.food.FoodConstants;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Only the viewer dies on screen. Never run the death pipeline, spawn loot or replay an inventory. */
final class MimicScene extends SessionPart {
    private static final SessionKey<MimicScene> KEY = new SessionKey<>(MimicScene::new);
    private static final int DURATION = 60;
    private static final int[] HEIGHTS = {0, 1, -1, 2, -2};
    private static final int[][] RING = {{10,0},{10,2},{9,4},{8,6},{7,7},{6,8},{4,9},{2,10}};
    private static final List<net.minecraft.world.item.Item> FALLBACK = List.of(Items.BOW,
            Items.WOODEN_SWORD, Items.STONE_SWORD, Items.COPPER_SWORD, Items.IRON_SWORD, Items.GOLDEN_SWORD,
            Items.DIAMOND_SWORD, Items.WOODEN_AXE, Items.STONE_AXE, Items.COPPER_AXE, Items.IRON_AXE,
            Items.GOLDEN_AXE, Items.DIAMOND_AXE);

    private final ServerPlayer owner;
    private EventRun run;
    private ServerPlayer copy;
    private final List<Horde.Gaze> gazes = new ArrayList<>();
    private final List<ItemEntity> drops = new ArrayList<>();
    private final List<ItemEntity> nearby = new ArrayList<>();
    private final Set<Monster> hidden = new HashSet<>();
    private int age;
    private MimicRun path;
    private final VecDeltaCodec codec = new VecDeltaCodec();

    private MimicScene(ServerPlayer owner) { this.owner = owner; }

    static boolean concealed(ServerPlayer viewer, Monster mob) {
        var part = KEY.find(viewer);
        return part != null && part.hidden.contains(mob);
    }

    static boolean active(ServerPlayer player) {
        var part = KEY.find(player);
        return part != null && part.run != null;
    }

    static boolean begin(EventRun run) {
        var p = run.player;
        if (!TravelSafety.ready(p) || p.isSpectator() || p.getAbilities().instabuild || p.wonGame
                || p.isChangingDimension() || p.isFallFlying() || !p.onGround() || p.isOnFire()
                || p.isUsingItem() || p.containerMenu != p.inventoryMenu || !p.inventoryMenu.getCarried().isEmpty()
                || !p.inventoryMenu.getCraftSlots().isEmpty()
                || !ScanBudget.radius(0, 10) || !safeArea(p.level(), p.blockPosition(), 4, run.scans))
            return run.fail(Text.pick("A safe place to stand is required.", "Нужно безопасное место под ногами."));

        var inventory = p.getInventory();
        var items = new ArrayList<ItemStack>();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            var stack = inventory.getItem(i);
            if (!stack.isEmpty()) items.add(stack);
        }
        var path = MimicRun.plan(run);
        if (path == null || landing(p, run.random, run.scans) == null)
            return run.fail("No safe spot for the mimic or return.");

        // Save through vanilla, including stats and advancements, before any simulated hit.
        var server = p.level().getServer();
        ((PlayerSaveAccessor)server.getPlayerList()).nightSignalsSave(p);
        var saved = server.overworld().getDataStorage().computeIfAbsent(SavedDataHorror.TYPE);
        saved.markMimicReturn(p.getUUID(), GlobalPos.of(p.level().dimension(), p.blockPosition()));
        var part = KEY.of(p);
        part.run = run;
        part.path = path;
        part.show(items);
        for (var mob : saved.survivors(p.getUUID()))
            if (mob.level() == p.level()) part.gazes.add(new Horde.Gaze(mob, p.position(), path.forward(), part.copy.getEyePosition()));
        part.watchKiller();
        if (!run.started()) run.start();
        if (GeyserPlayers.isBedrock(p.getUUID())) part.finish();
        return true;
    }

    // A bounded local probe. Reject unloaded columns, deep drops, lava behind walls and at the world floor.
    private static boolean safeArea(ServerLevel level, BlockPos center, int r, ScanBudget scans) {
        int x = center.getX(), z = center.getZ();
        if (center.getY() <= level.getMinY() + 5 || !level.isInWorldBounds(center.above())
                || !CommonClass.loadedArea(level, x-r, z-r, x+r, z+r)) return false;
        var pos = new BlockPos.MutableBlockPos();
        for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
            boolean supported = false;
            for (int dy = -5; dy <= r; dy++) {
                if (!scans.take()) return false;
                pos.set(x+dx, center.getY()+dy, z+dz);
                var state = level.getBlockState(pos);
                if (state.getFluidState().is(FluidTags.LAVA) || state.is(Blocks.LAVA_CAULDRON)) return false;
                if (dy < 0 && !state.getCollisionShape(level, pos).isEmpty()) supported = true;
            }
            if (!supported) return false;
        }
        return floor(level, center.below()) && level.isEmptyBlock(center) && level.isEmptyBlock(center.above());
    }

    static boolean floor(ServerLevel level, BlockPos pos) {
        var state = level.getBlockState(pos);
        return !state.is(Blocks.MAGMA_BLOCK) && !state.is(Blocks.CACTUS)
                && state.getFluidState().isEmpty() && state.isCollisionShapeFullBlock(level, pos);
    }

    private static BlockPos landing(ServerPlayer p, RandomSource random, ScanBudget scans) {
        var level = p.level();
        int first = random.nextInt(32);
        for (int n = 0; n < 32; n++) {
            int index = (first + n) % 32;
            int[] offset = RING[index % 8];
            int x = offset[0], z = offset[1];
            for (int turns = index / 8; turns > 0; turns--) {
                int old = x;
                x = -z;
                z = old;
            }
            var base = p.blockPosition().offset(x, 0, z);
            if (!level.getWorldBorder().isWithinBounds(base) || !level.isLoaded(base)) continue;
            for (int dy : HEIGHTS) {
                if (!scans.take()) return null;
                var pos = base.above(dy);
                if (!level.isEmptyBlock(pos) || !level.isEmptyBlock(pos.above()) || !floor(level, pos.below())
                        || !safeArea(level, pos, 2, scans) || TravelSafety.occupied(level, pos, pos.above())) continue;
                var box = new AABB(pos).expandTowards(0, 1, 0);
                if (level.noCollision(box) && level.getEntities(p, box).isEmpty()) return pos;
            }
        }
        return null;
    }

    /** Vanilla has loaded the player's original chunks and data. Consume once, even if the terrain changed. */
    static boolean rejoin(ServerPlayer p) {
        var saved = p.level().getServer().overworld().getDataStorage().get(SavedDataHorror.TYPE);
        var origin = saved == null ? null : saved.takeMimicReturn(p.getUUID());
        if (origin == null) return false;
        // Saturation is capped by hunger. Refill both even if the landing is no longer safe.
        var food = p.getFoodData();
        food.setFoodLevel(FoodConstants.MAX_FOOD);
        food.setSaturation(FoodConstants.MAX_SATURATION);
        if (origin.dimension() == p.level().dimension() && origin.pos().equals(p.blockPosition()) && TravelSafety.ready(p)) {
            var pos = landing(p, PlayerEvents.random(p), new ScanBudget());
            if (pos != null) {
                TravelSafety.stopMotion(p);
                p.connection.teleport(pos.getX()+.5, pos.getY(), pos.getZ()+.5, Mth.wrapDegrees(p.getYRot()+180), 0);
            }
        }
        return true;
    }

    static ItemStack weapon(List<ItemStack> items, RandomSource random) {
        var weapons = items.stream().filter(s -> !s.is(Items.NETHERITE_SWORD) && !s.is(Items.NETHERITE_AXE)
                && !s.is(Items.NETHERITE_SPEAR) && (s.is(ItemTags.SWORDS) || s.is(ItemTags.AXES)
                || s.is(ItemTags.SPEARS) || s.is(Items.MACE) || s.is(Items.BOW) || s.is(Items.CROSSBOW)
                || s.is(Items.TRIDENT))).toList();
        return weapons.isEmpty() ? new ItemStack(FALLBACK.get(random.nextInt(FALLBACK.size())))
                : weapons.get(random.nextInt(weapons.size()));
    }

    private static SoundEvent attackSound(ItemStack weapon) {
        if (weapon.is(Items.BOW)) return SoundEvents.ARROW_SHOOT;
        if (weapon.is(Items.CROSSBOW)) return SoundEvents.CROSSBOW_SHOOT;
        if (weapon.is(Items.TRIDENT)) return SoundEvents.TRIDENT_HIT;
        if (weapon.is(Items.MACE)) return SoundEvents.MACE_SMASH_GROUND;
        if (weapon.is(Items.WOODEN_SPEAR)) return SoundEvents.SPEAR_WOOD_HIT.value();
        if (weapon.is(ItemTags.SPEARS)) return SoundEvents.SPEAR_HIT.value();
        if (weapon.is(ItemTags.SWORDS)) return SoundEvents.PLAYER_ATTACK_SWEEP;
        return SoundEvents.PLAYER_ATTACK_STRONG;
    }

    private static ItemStack visual(ItemStack stack) {
        var item = new ItemStack(stack.getItem(), stack.getCount());
        item.copyFrom(DataComponents.ITEM_MODEL, stack);
        item.copyFrom(DataComponents.CUSTOM_MODEL_DATA, stack);
        item.copyFrom(DataComponents.DYED_COLOR, stack);
        if (item.hasFoil() != stack.hasFoil()) item.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, stack.hasFoil());
        return item;
    }

    private void show(List<ItemStack> items) {
        var start = path.start();
        var connection = owner.connection;
        var profile = owner.getGameProfile();
        var level = owner.level();
        var chosen = weapon(items, run.random);
        var name = Component.literal(profile.name());
        var message = Component.translatable(chosen.is(Items.BOW) || chosen.is(Items.CROSSBOW)
                ? "death.attack.arrow.item" : "death.attack.player.item", name, name,
                Component.literal("[").append(chosen.getStyledHoverName()).append("]"));

        copy = new ServerPlayer(level.getServer(), level,
                new GameProfile(Profiles.visualId(profile.id()), profile.name(), profile.properties()),
                ClientInformation.createDefault());
        copy.getEntityData().set(PlayerAccessor.getDataPlayerModeCustomisation(), (byte)255);
        // Use vanilla's death toss on the unregistered double. Never call dropAll or addFreshEntity.
        copy.setPos(owner.getX(), owner.getEyeY() - copy.getEyeHeight(), owner.getZ());
        copy.getRandom().setSeed(run.random.nextLong());
        for (var stack : items) {
            var drop = copy.createItemStackToDrop(visual(stack), true, false);
            drops.add(drop);
            if (drop.getDeltaMovement().dot(path.forward()) > 0) nearby.add(drop);
        }
        copy.snapTo(start, MimicRun.yaw(owner.position().subtract(start)), 20);
        copy.setYHeadRot(copy.getYRot());
        copy.setSprinting(true);
        codec.setBase(start);
        copy.connection = connection;
        try {
            connection.send(new ClientboundPlayerInfoUpdatePacket(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER, copy));
        } finally {
            copy.connection = null;
        }
        connection.send(new ClientboundAddEntityPacket(copy.getId(), copy.getUUID(), start.x, start.y, start.z,
                copy.getXRot(), copy.getYRot(), EntityTypes.PLAYER, 0, Vec3.ZERO, copy.getYRot()));
        connection.send(new ClientboundSetEntityDataPacket(copy.getId(), copy.getEntityData().getNonDefaultValues()));
        connection.send(new ClientboundSetEquipmentPacket(copy.getId(), List.of(Pair.of(EquipmentSlot.MAINHAND, visual(chosen)))));
        connection.send(new ClientboundRotateHeadPacket(copy, Mth.packDegrees(copy.getYRot())));
        connection.send(new ClientboundSwingAnimationPacket(copy, InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT));
        PrivateSound.sound(owner, start.x, start.y + 1, start.z, attackSound(chosen), SoundSource.PLAYERS, 1, 1);
        if (chosen.is(Items.BOW) || chosen.is(Items.CROSSBOW))
            PrivateSound.sound(owner, owner.blockPosition(), SoundEvents.ARROW_HIT, SoundSource.PLAYERS, .8f, 1);
        connection.send(new ClientboundHurtAnimationPacket(owner.getId(), 0));
        PrivateSound.sound(owner, owner.blockPosition(), SoundEvents.PLAYER_DEATH, SoundSource.PLAYERS, 1, 1);
        if (level.getGameRules().get(GameRules.IMMEDIATE_RESPAWN))
            connection.send(new ClientboundGameEventPacket(ClientboundGameEventPacket.IMMEDIATE_RESPAWN, 0));
        connection.send(new ClientboundPlayerCombatKillPacket(owner.getId(), message));
        owner.sendSystemMessage(message);
        for (var drop : drops) {
            connection.send(new ClientboundAddEntityPacket(drop.getId(), drop.getUUID(), drop.getX(), drop.getY(),
                    drop.getZ(), 0, 0, EntityTypes.ITEM, 0, drop.getDeltaMovement(), 0));
            connection.send(new ClientboundSetEntityDataPacket(drop.getId(), drop.getEntityData().getNonDefaultValues()));
        }
    }

    @Override void tick() {
        if (run == null || !run.live()) return;
        if (!run.valid()) {
            stop(true);
            return;
        }
        age++;
        int stride = age - (gazes.isEmpty() ? 3 : 6);
        if (stride >= 0 && stride < path.steps().size()) {
            var next = path.steps().get(stride);
            if (!MimicRun.clear(run, copy.position(), next)) {
                run.cancel("Mimic route blocked.");
                stop(true);
                return;
            }
            move(next);
        }
        watchKiller();
        if (stride == path.sprintTicks()) {
            copy.setSprinting(false);
            var data = copy.getEntityData().packDirty();
            if (data != null) owner.connection.send(new ClientboundSetEntityDataPacket(copy.getId(), data));
        }
        nearby.removeIf(this::advanceDrop);
        if (age >= DURATION - 20) watchPlayer();
        if (age == DURATION) finish();
    }

    // The client simulates these items. Mirror dry movement for pickup checks without ticking real
    // entities, merging them with world drops or applying pressure plate and block effects.
    private boolean advanceDrop(ItemEntity drop) {
        var level = owner.level();
        var pos = drop.blockPosition();
        if (!run.scans.take() || !CommonClass.loadedArea(level, pos.getX()-2, pos.getZ()-2, pos.getX()+2, pos.getZ()+2)
                || !level.getFluidState(pos).isEmpty()) return true;
        var velocity = drop.getDeltaMovement().add(0, -drop.getGravity(), 0);
        var delta = Entity.collideBoundingBox(drop, velocity, drop.getBoundingBox(), level, List.of());
        drop.setPos(drop.position().add(delta));
        boolean landed = velocity.y < 0 && delta.y != velocity.y;
        float drag = .98f;
        if (landed) drag *= level.getBlockState(drop.getBlockPosBelowThatAffectsMyMovement()).getBlock().getFriction();
        drop.setDeltaMovement(delta.x == velocity.x ? velocity.x * drag : 0,
                delta.y == velocity.y ? velocity.y * .98f : 0, delta.z == velocity.z ? velocity.z * drag : 0);

        // The private scene allows pickup on landing so the runner can collect items mid-stride.
        if (!landed || drop.position().subtract(owner.position()).dot(path.forward()) <= 0
                || !withinReach(copy, drop) || !run.scans.canTrace(1)) return false;
        run.scans.chargeRay();
        if (!copy.hasLineOfSight(drop)) return false;
        owner.connection.send(new ClientboundTakeItemEntityPacket(drop.getId(), copy.getId(), drop.getItem().getCount()));
        return true;
    }

    // Match the standing pickup box in Player.aiStep.
    static boolean withinReach(ServerPlayer player, ItemEntity drop) {
        return player.getBoundingBox().inflate(1, .5, 1).intersects(drop.getBoundingBox());
    }

    private void watchKiller() {
        for (var gaze : gazes) gaze.follow(copy.getEyePosition(), age);
        if (gazes.isEmpty() || age < 6) return;
        // Give moving survivors time to step aside. Hide stragglers only from this viewer.
        var level = owner.level();
        boolean changed = false;
        for (var mob : level.getEntitiesOfClass(Monster.class, owner.getBoundingBox().inflate(8, 3, 8))) {
            if (hidden.contains(mob) || !Horde.inView(mob, owner.position(), path.forward())) continue;
            if (gazes.stream().noneMatch(g -> g.steppingAside(mob))) changed |= hidden.add(mob);
        }
        if (changed && level.getEntity(owner.getId()) == owner) level.getChunkSource().chunkMap.move(owner);
    }

    private void watchPlayer() {
        var toEyes = owner.getEyePosition().subtract(copy.getEyePosition());
        float yaw = MimicRun.yaw(toEyes);
        float pitch = (float)-Math.toDegrees(Math.atan2(toEyes.y, toEyes.horizontalDistance()));
        float head = Mth.approachDegrees(copy.getYHeadRot(), yaw, 24);
        float body = Mth.approachDegrees(copy.getYRot(), yaw, 14);
        float tilt = Mth.approach(copy.getXRot(), pitch, 6);
        if (body != copy.getYRot() || tilt != copy.getXRot())
            owner.connection.send(new ClientboundMoveEntityPacket.Rot(copy.getId(),
                    Mth.packDegrees(body), Mth.packDegrees(tilt), true));
        if (head != copy.getYHeadRot())
            owner.connection.send(new ClientboundRotateHeadPacket(copy, Mth.packDegrees(head)));
        copy.setYRot(body);
        copy.setXRot(tilt);
        copy.setYHeadRot(head);
    }

    private void move(Vec3 next) {
        float yaw = MimicRun.yaw(next.subtract(copy.position()));
        byte packed = Mth.packDegrees(yaw);
        owner.connection.send(new ClientboundMoveEntityPacket.PosRot(copy.getId(), codec.tryEncode(next),
                packed, Mth.packDegrees(18), true));
        if (packed != Mth.packDegrees(copy.getYHeadRot()))
            owner.connection.send(new ClientboundRotateHeadPacket(copy, packed));
        codec.setBase(next);
        copy.setPos(next);
        copy.setYRot(yaw);
        copy.setXRot(18);
        copy.setYHeadRot(yaw);
    }

    private void finish() {
        run.complete();
        owner.connection.disconnect(PlayerList.DUPLICATE_LOGIN_DISCONNECT_MESSAGE);
    }

    @Override void stop(boolean connected) {
        if (run == null) return;
        if (run.phase() != EventOutcome.Phase.COMPLETED && connected) {
            owner.level().getServer().overworld().getDataStorage().computeIfAbsent(SavedDataHorror.TYPE)
                    .takeMimicReturn(owner.getUUID());
            if (owner.isAlive()) {
                owner.connection.send(new ClientboundContainerClosePacket(owner.inventoryMenu.containerId));
                if (owner.level().getGameRules().get(GameRules.IMMEDIATE_RESPAWN))
                    owner.connection.send(new ClientboundGameEventPacket(ClientboundGameEventPacket.IMMEDIATE_RESPAWN, 1));
            }
            owner.connection.send(new ClientboundRemoveEntitiesPacket(copy.getId()));
            owner.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(copy.getUUID())));
            owner.connection.send(new ClientboundRemoveEntitiesPacket(drops.stream().mapToInt(ItemEntity::getId).toArray()));
        }
        run = null;
        copy = null;
        path = null;
        gazes.forEach(Horde.Gaze::detach);
        gazes.clear();
        if (!hidden.isEmpty()) {
            hidden.clear();
            if (connected && owner.level().getEntity(owner.getId()) == owner)
                owner.level().getChunkSource().chunkMap.move(owner);
        }
        drops.clear();
        nearby.clear();
        age = 0;
    }
}
