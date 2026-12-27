/*
 * Voxelyn Carry, a modified version of Carry On (https://github.com/Tschipp/CarryOn).
 *
 * GNU Lesser General Public License v3
 * Copyright (C) 2024 Tschipp (Carry On, tschipp.carryon.common.carry.PlacementHandler)
 * Modified in 2026 for Voxelyn Carry: state kept in a Voxelyn attachment; no scripts or carried players; a load that can't be read any more is dropped instead of becoming a placeholder entity.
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

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.equine.Horse;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/** Putting carried things down. Everything here runs on the server thread. */
public final class Placement {
    private Placement() {}

    /**
     * Puts the carried block down at a clicked block, or next to it.
     *
     * @return true if the block was placed
     */
    public static boolean tryPlaceBlock(ServerPlayer player, BlockPos pos, Direction facing) {
        CarryData carry = Carrying.get(player);
        if (!carry.isCarrying(CarryData.Type.BLOCK) || Carrying.actedThisTick(player)) {
            return false;
        }
        ServerLevel level = player.level();
        BlockState state = carry.blockState();
        Vec3 location = player.pick(20, 1, false).getLocation();

        BlockPlaceContext context = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, ItemStack.EMPTY, BlockHitResult.miss(location, facing, pos));
        if (!canReplace(level, pos, context)) {
            pos = pos.relative(facing);
        }
        context = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, ItemStack.EMPTY, BlockHitResult.miss(location, facing, pos));

        state = placementState(state, player, context, pos);
        boolean canPlace = !level.isOutsideBuildHeight(pos) && state.canSurvive(level, pos) && net.voxelyn.api.world.Protection.mayPlace(player, level, pos)
                && canReplace(level, pos, context) && level.isUnobstructed(state, pos, CollisionContext.of(player));
        if (!canPlace) {
            refuse(player);
            return false;
        }

        setBlockWithData(level, pos, state, carry);
        level.updateNeighborsAt(pos.below(), level.getBlockState(pos.below()).getBlock());
        Carrying.clear(player);
        BlockPos placedPos = pos;
        state.getSounds(level).placeSound().ifPresent(sound -> level.playSound(null, placedPos, sound, SoundSource.BLOCKS, 1.0f, 0.5f));
        player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, true);
        return true;
    }

    private static void setBlockWithData(ServerLevel level, BlockPos pos, BlockState state, CarryData carry) {
        level.setBlockAndUpdate(pos, state);
        BlockEntity blockEntity = carry.createBlockEntity(pos, state, level.registryAccess());
        if (blockEntity != null) {
            level.getChunkAt(pos).removeBlockEntity(pos);
            blockEntity.setBlockState(state);
            level.setBlockEntity(blockEntity);
            blockEntity.setChanged();
        }
    }

    private static boolean canReplace(ServerLevel level, BlockPos pos, BlockPlaceContext context) {
        return level.getBlockState(pos).canBeReplaced(context) && level.getBlockEntity(pos) == null;
    }

    private static BlockState placementState(BlockState state, ServerPlayer player, BlockPlaceContext context, BlockPos pos) {
        BlockState placementState = state.getBlock().getStateForPlacement(context);
        if (placementState == null || placementState.getBlock() != state.getBlock()) {
            placementState = state;
        }
        for (Property<?> property : placementState.getProperties()) {
            // The block keeps the state it was picked up in, but turns to face the way it is put down.
            if (property.getValueClass() == Direction.class || property.getValueClass() == Direction.Axis.class
                    || CarryLists.isPropertyException(property)) {
                state = copyProperty(state, placementState, property);
            }
        }
        BlockState updated = Block.updateFromNeighbourShapes(state, player.level(), pos);
        if (updated.getBlock() == state.getBlock()) {
            state = updated;
        }
        if (placementState.hasProperty(BlockStateProperties.WATERLOGGED) && state.hasProperty(BlockStateProperties.WATERLOGGED)) {
            state = state.setValue(BlockStateProperties.WATERLOGGED, placementState.getValue(BlockStateProperties.WATERLOGGED));
        }
        return state;
    }

    private static <T extends Comparable<T>> BlockState copyProperty(BlockState to, BlockState from, Property<T> property) {
        return to.hasProperty(property) ? to.setValue(property, from.getValue(property)) : to;
    }

    /**
     * Puts the carried entity down at a clicked block, or next to it.
     *
     * @return true if the entity is back in the world
     */
    public static boolean tryPlaceEntity(ServerPlayer player, BlockPos pos, Direction facing) {
        CarryData carry = Carrying.get(player);
        if (!carry.isCarrying(CarryData.Type.ENTITY) || Carrying.actedThisTick(player)) {
            return false;
        }
        ServerLevel level = player.level();
        BlockPlaceContext context = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, ItemStack.EMPTY, BlockHitResult.miss(player.position(), facing, pos));
        if (!level.getBlockState(pos).canBeReplaced(context)) {
            pos = pos.relative(facing);
            context = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, ItemStack.EMPTY, BlockHitResult.miss(player.position(), facing, pos));
        }
        if (!level.getBlockState(pos).canBeReplaced(context) || level.isOutsideBuildHeight(pos)) {
            refuse(player);
            return false;
        }

        Optional<Entity> made = carry.createEntity(level, CarryMod.problems());
        if (made.isEmpty()) {
            CarryMod.log().error("Carried entity of {} can't be read any more; dropping it. Data: {}", player.getName().getString(), carry.entityTag());
            Carrying.clear(player);
            return false;
        }
        Entity entity = made.get();
        entity.setPos(Vec3.atBottomCenterOf(pos));
        if (!level.addFreshEntity(entity)) {
            spawnRefused(player, entity);
            return false;
        }
        if (entity instanceof Mob mob) {
            mob.playAmbientSound();
        }
        player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, true);
        Carrying.clear(player);
        return true;
    }

    /** Puts the carried entity on top of the clicked entity, or on top of whatever already rides it. */
    public static void tryStackEntity(ServerPlayer player, Entity clicked) {
        if (!Settings.STACKABLE_ENTITIES.getAsBoolean() || !CarryMod.STACK.allows(player)) {
            return;
        }
        CarryData carry = Carrying.get(player);
        if (!carry.isCarrying(CarryData.Type.ENTITY) || Carrying.actedThisTick(player)) {
            return;
        }
        ServerLevel level = player.level();
        Optional<Entity> made = carry.createEntity(level, CarryMod.problems());
        if (made.isEmpty()) {
            return;
        }
        Entity held = made.get();
        double heldSize = Sizes.height(held) * Sizes.width(held);
        double distance = clicked.blockPosition().distSqr(player.blockPosition());
        Entity lowest = clicked.getRootVehicle();
        if (passengerCount(lowest) >= Settings.MAX_ENTITY_STACK_LIMIT.getAsInt() - 1) {
            refuse(player);
            return;
        }
        Entity top = topPassenger(lowest);
        if (!CarryLists.isStackingPermitted(top)) {
            return;
        }
        double topSize = Sizes.height(top) * Sizes.width(top);
        if (Settings.ENTITY_SIZE_MATTERS_STACKING.getAsBoolean() && heldSize > topSize) {
            refuse(player);
            return;
        }
        if (top instanceof Horse horse) {
            horse.setTamed(true);
        }
        double x = clicked.getX();
        double y = clicked.getY();
        double z = clicked.getZ();
        if (distance < 6) {
            held.setPos(x, y + 2.6, z);
            if (!level.addFreshEntity(held)) {
                spawnRefused(player, held);
                return;
            }
            held.teleportTo(x, y, z);
        } else {
            held.setPos(x, y, z);
            if (!level.addFreshEntity(held)) {
                spawnRefused(player, held);
                return;
            }
        }
        held.startRiding(top, false, false);
        // Vanilla tells players tracking the vehicle about new passengers, but not the vehicle itself.
        if (top instanceof ServerPlayer vehicle) {
            vehicle.connection.send(new ClientboundSetPassengersPacket(vehicle));
        }
        player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, true);
        Carrying.clear(player);
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.HORSE_SADDLE.value(), SoundSource.PLAYERS, 0.5f, 1.5f);
    }

    /**
     * Puts whatever the player carries down near them without a click: when they die, are hurt, or an admin says so.
     * A block with no room anywhere near that the player may build in drops as an item with its contents inside.
     */
    public static void placeCarried(ServerPlayer player) {
        CarryData carry = Carrying.get(player);
        ServerLevel level = player.level();
        if (carry.isCarrying(CarryData.Type.ENTITY)) {
            Optional<Entity> made = carry.createEntity(level, CarryMod.problems());
            if (made.isPresent()) {
                Entity entity = made.get();
                entity.setPos(entityDropPos(entity, player));
                if (!level.addFreshEntity(entity)) {
                    spawnRefused(player, entity);
                }
            }
        } else if (carry.isCarrying(CarryData.Type.BLOCK)) {
            BlockPos at = player.blockPosition();
            BlockPlaceContext context = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, ItemStack.EMPTY,
                    BlockHitResult.miss(Vec3.atCenterOf(at), Direction.DOWN, at));
            BlockState state = placementState(carry.blockState(), player, context, at);
            BlockPos pos = freePlaceNear(state, player);
            if (pos != null) {
                setBlockWithData(level, pos, state, carry);
            } else {
                dropAsItem(player, carry);
            }
        }
        Carrying.clear(player);
    }

    private static void dropAsItem(ServerPlayer player, CarryData carry) {
        BlockState state = carry.blockState();
        ItemStack stack = new ItemStack(state.getBlock());
        if (stack.isEmpty()) {
            CarryMod.log().warn("No room to put down the {} carried by {}, and it has no item to drop", state, player.getName().getString());
            return;
        }
        BlockEntity blockEntity = carry.createBlockEntity(player.blockPosition(), state, player.level().registryAccess());
        if (blockEntity != null) {
            TagValueOutput output = TagValueOutput.createWithContext(CarryMod.problems(), player.level().registryAccess());
            blockEntity.saveCustomOnly(output);
            blockEntity.removeComponentsFromTag(output);
            BlockItem.setBlockEntityData(stack, blockEntity.getType(), output);
            stack.applyComponents(blockEntity.collectComponents());
        }
        player.spawnAtLocation(player.level(), stack);
    }

    private static List<BlockPos> nearbyPositions(ServerPlayer player) {
        BlockPos p = player.blockPosition();
        int distance = 15;
        List<BlockPos> positions = new ArrayList<>();
        for (int j = 0; j < distance * 2; j++) {
            for (int i = 0; i < distance * 2; i++) {
                for (int k = 0; k < distance * 2; k++) {
                    int x = i % 2 == 0 ? i / 2 : -(i / 2);
                    int y = j % 2 == 0 ? j / 2 : -(j / 2);
                    int z = k % 2 == 0 ? k / 2 : -(k / 2);
                    positions.add(new BlockPos(p.getX() + x, p.getY() + y, p.getZ() + z));
                }
            }
        }
        positions.sort(Comparator.comparingDouble(pos -> player.distanceToSqr(Vec3.atCenterOf(pos))));
        return positions;
    }

    private static Vec3 entityDropPos(Entity entity, ServerPlayer player) {
        ServerLevel level = player.level();
        EntityDimensions dimensions = entity.getDimensions(entity.getPose());
        if (level.noCollision(entity, dimensions.makeBoundingBox(player.position()))) {
            return player.position();
        }
        for (BlockPos candidate : nearbyPositions(player)) {
            Vec3 pos = Vec3.atBottomCenterOf(candidate);
            if (!level.isOutsideBuildHeight(candidate) && level.noCollision(entity, dimensions.makeBoundingBox(pos))) {
                return pos;
            }
        }
        return player.position();
    }

    private static BlockPos freePlaceNear(BlockState state, ServerPlayer player) {
        ServerLevel level = player.level();
        for (BlockPos candidate : nearbyPositions(player)) {
            BlockPlaceContext context = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, ItemStack.EMPTY,
                    BlockHitResult.miss(Vec3.atCenterOf(candidate), Direction.DOWN, candidate));
            if (!level.isOutsideBuildHeight(candidate) && state.canSurvive(level, candidate) && canReplace(level, candidate, context)
                    && level.isUnobstructed(state, candidate, CollisionContext.of(player))
                    && net.voxelyn.api.world.Protection.mayPlace(player, level, candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private static void refuse(ServerPlayer player) {
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.LAVA_POP, SoundSource.PLAYERS, 0.5f, 0.5f);
    }

    private static void spawnRefused(ServerPlayer player, Entity entity) {
        CarryMod.log().warn("Could not put down carried entity {}: the world refused it", entity);
        refuse(player);
    }

    private static int passengerCount(Entity entity) {
        int count = 0;
        while (entity.isVehicle() && !entity.getPassengers().isEmpty()) {
            entity = entity.getPassengers().get(0);
            count++;
        }
        return count;
    }

    private static Entity topPassenger(Entity entity) {
        while (entity.isVehicle() && !entity.getPassengers().isEmpty()) {
            entity = entity.getPassengers().get(0);
        }
        return entity;
    }
}
