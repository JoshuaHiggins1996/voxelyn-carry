/*
 * Voxelyn Carry, a modified version of Carry On (https://github.com/Tschipp/CarryOn).
 *
 * GNU Lesser General Public License v3
 * Copyright (C) 2024 Tschipp (Carry On, tschipp.carryon.common.carry.PickupHandler)
 * Modified in 2026 for Voxelyn Carry: permission nodes through Voxelyn's permission system; slowdown as a movement speed modifier instead of the Slowness effect; no scripts, custom pickup conditions or picking up players.
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either
 * version 3 of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301, USA.
 */
package net.voxelyn.carry;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityReference;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragonPart;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.GameMasterBlock;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.Vec3;
import net.voxelyn.api.permission.PermissionChecks;
import net.voxelyn.api.permission.PermissionDefault;

/** Picking things up. Everything here runs on the server thread. */
public final class Pickup {
    private Pickup() {}

    /** The checks that don't depend on what is being picked up. */
    public static boolean canCarryGeneral(ServerPlayer player) {
        if (!player.getMainHandItem().isEmpty() || !player.getOffhandItem().isEmpty()) {
            return false;
        }
        if (!player.isShiftKeyDown()) {
            return false;
        }
        if (Carrying.get(player).isCarrying()) {
            return false;
        }
        // Never pick up and put down in the same tick (one click can arrive for both hands).
        if (Carrying.actedThisTick(player)) {
            return false;
        }
        GameType mode = player.gameMode.getGameModeForPlayer();
        return mode != GameType.SPECTATOR && mode != GameType.ADVENTURE;
    }

    private static boolean isInDistance(ServerPlayer player, Vec3 pos, double distanceScale) {
        double max = Settings.MAX_DISTANCE.getAsDouble() * distanceScale;
        return player.distanceToSqr(pos) < max * max;
    }

    private static boolean isBlockInDistance(ServerPlayer player, BlockPos pos) {
        double scale = 1;
        if (Settings.SCALE_DISTANCE.getAsBoolean()) {
            scale = player.getAttributeValue(Attributes.BLOCK_INTERACTION_RANGE) / player.getAttributeBaseValue(Attributes.BLOCK_INTERACTION_RANGE);
        }
        return isInDistance(player, Vec3.atCenterOf(pos), scale);
    }

    private static boolean isEntityInDistance(ServerPlayer player, Entity entity) {
        double scale = 1;
        if (Settings.SCALE_DISTANCE.getAsBoolean()) {
            scale = player.getAttributeValue(Attributes.ENTITY_INTERACTION_RANGE) / player.getAttributeBaseValue(Attributes.ENTITY_INTERACTION_RANGE);
        }
        return isInDistance(player, entity.position(), scale);
    }

    /** The permission id for one kind of block or entity: {@code carry.block.minecraft.chest}. */
    static String permissionFor(String kind, Identifier id) {
        String path = id.getPath().replaceAll("[^a-z0-9_-]", "_");
        String namespace = id.getNamespace().replaceAll("[^a-z0-9_-]", "_");
        return CarryMod.ID + "." + kind + "." + namespace + "." + path;
    }

    /**
     * Picks up the block at a position if everything allows it.
     *
     * @return true if the player now carries the block
     */
    public static boolean tryPickUpBlock(ServerPlayer player, BlockPos pos, ServerLevel level) {
        if (!isBlockInDistance(player, pos) || !canCarryGeneral(player)) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (state.isAir()) {
            return false;
        }
        // Claims, spawn protection, the world border: taking a block away is breaking it, as far as they care.
        if (!net.voxelyn.api.world.Protection.mayBreak(player, level, pos)) {
            return false;
        }
        // Command, structure and jigsaw blocks: only players the game lets break and place them.
        if (state.getBlock() instanceof GameMasterBlock && !player.canUseGameMasterBlocks()) {
            return false;
        }
        if (!CarryMod.PICKUP_BLOCK.allows(player)
                || !PermissionChecks.allows(player, permissionFor("block", BuiltInRegistries.BLOCK.getKey(state.getBlock())), PermissionDefault.EVERYONE)) {
            return false;
        }
        boolean bypassLists = CarryMod.BYPASS_LISTS.allows(player);
        boolean bypassLimits = player.gameMode.isCreative() || CarryMod.BYPASS_LIMITS.allows(player);
        if (!bypassLists && !CarryLists.isPermitted(state)) {
            return false;
        }
        // Two-block-tall blocks that use the vanilla half property would leave their other half behind.
        if (hasPropertyType(state, DoorBlock.HALF)) {
            return false;
        }
        if (state.getDestroySpeed(level, pos) == -1 && !bypassLimits && !Settings.PICKUP_UNBREAKABLE_BLOCKS.getAsBoolean()) {
            return false;
        }
        if (blockEntity == null && !Settings.PICKUP_ALL_BLOCKS.getAsBoolean()) {
            return false;
        }
        if (blockEntity instanceof BaseContainerBlockEntity container && container.isLocked()) {
            return false;
        }

        CarryData carry = CarryData.ofBlock(state, blockEntity, level.registryAccess(), player.getInventory().getSelectedSlot(), CarryMod.problems());
        carry = carry.withSlowLevel(blockSlowLevel(carry));

        // The block entity goes first, so a container doesn't spill its contents when the block is removed.
        level.removeBlockEntity(pos);
        level.removeBlock(pos, false);

        Carrying.set(player, carry);
        state.getSounds(level).hitSound().ifPresent(sound -> level.playSound(null, pos, sound, SoundSource.BLOCKS, 1.0f, 0.5f));
        player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, true);
        return true;
    }

    /**
     * Picks up an entity if everything allows it.
     *
     * @return true if the player now carries the entity
     */
    public static boolean tryPickupEntity(ServerPlayer player, Entity entity) {
        if (!isEntityInDistance(player, entity)) {
            return false;
        }
        if (entity instanceof EnderDragonPart part) {
            entity = part.parentMob;
        }
        if (!canCarryGeneral(player)) {
            return false;
        }
        // Carrying other players isn't part of this mod.
        if (entity instanceof Player || entity.isRemoved() || entity.getInvulnerableTime() != 0) {
            return false;
        }
        // Command block and spawner minecarts: the game lets only operators bring these into the world with their data.
        if (entity.getType().onlyOpCanSetNbt() && !player.canUseGameMasterBlocks()) {
            return false;
        }
        if (entity instanceof TamableAnimal tame) {
            EntityReference<LivingEntity> owner = tame.getOwnerReference();
            if (owner != null) {
                UUID ownerId = owner.getUUID();
                if (!ownerId.equals(player.getUUID())) {
                    return false;
                }
            }
        }
        if (!CarryMod.PICKUP_ENTITY.allows(player)
                || !PermissionChecks.allows(player, permissionFor("entity", BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType())), PermissionDefault.EVERYONE)) {
            return false;
        }
        boolean bypassLists = CarryMod.BYPASS_LISTS.allows(player);
        boolean bypassLimits = player.gameMode.isCreative() || CarryMod.BYPASS_LIMITS.allows(player);
        if (!bypassLists && !CarryLists.isPermitted(entity)) {
            // Baby animals can be carried even when the grown animal is denied.
            boolean baby = entity instanceof AgeableMob ageable && (ageable.getAge() < 0 || ageable.isBaby());
            if (!(Settings.ALLOW_BABIES.getAsBoolean() && baby)) {
                return false;
            }
        }
        if (!bypassLimits) {
            if (!Settings.PICKUP_HOSTILE_MOBS.getAsBoolean() && entity.getType().getCategory() == MobCategory.MONSTER) {
                return false;
            }
            if (Settings.MAX_ENTITY_HEIGHT.getAsDouble() < Sizes.relativeHeight(player, entity)
                    || Settings.MAX_ENTITY_WIDTH.getAsDouble() < Sizes.relativeWidth(player, entity)) {
                return false;
            }
        }

        entity.ejectPassengers();
        entity.stopRiding();
        if (entity instanceof Animal animal) {
            animal.dropLeash();
        }

        CarryData carry = CarryData.ofEntity(entity, player.getInventory().getSelectedSlot(), CarryMod.problems());
        carry = carry.withSlowLevel(entitySlowLevel(player, entity));
        // Taken out of the world without dying: no drops, no death effects.
        entity.remove(Entity.RemovalReason.UNLOADED_WITH_PLAYER);

        player.level().playSound(null, player.getOnPos(), SoundEvents.ARMOR_EQUIP_GENERIC.value(), SoundSource.AMBIENT, 1.0f, 0.5f);
        Carrying.set(player, carry);
        player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, true);
        // The client also ran its own interaction with the entity (taking an allay's item, say), so correct it.
        player.containerMenu.sendAllDataToRemote();
        return true;
    }

    private static int blockSlowLevel(CarryData carry) {
        int level = 1;
        if (Settings.HEAVY_BLOCKS.getAsBoolean()) {
            level = carry.dataSize() / 500;
        }
        return Math.clamp((int) (level * Settings.BLOCK_SLOWNESS_MULTIPLIER.getAsDouble()), 0, 4);
    }

    private static int entitySlowLevel(ServerPlayer player, Entity entity) {
        int level = 1;
        if (Settings.HEAVY_ENTITIES.getAsBoolean()) {
            level = (int) Sizes.relativeArea(player, entity);
        }
        return Math.clamp((int) (level * Settings.ENTITY_SLOWNESS_MULTIPLIER.getAsDouble()), 0, 4);
    }

    private static <T extends Comparable<T>> boolean hasPropertyType(BlockState state, Property<T> wanted) {
        for (Property<?> property : state.getProperties()) {
            if (property.getValueClass().equals(wanted.getValueClass())) {
                return true;
            }
        }
        return false;
    }
}
