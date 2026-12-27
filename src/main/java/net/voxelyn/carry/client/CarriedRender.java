/*
 * Voxelyn Carry, a modified version of Carry On (https://github.com/Tschipp/CarryOn).
 *
 * GNU Lesser General Public License v3
 * Copyright (C) 2024 Tschipp (Carry On, tschipp.carryon.client.render.CarriedObjectRender and CarryRenderHelper)
 * Modified in 2026 for Voxelyn Carry: what to draw is read from the player in the extract phase and carried on the render state; no script or config model overrides.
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
package net.voxelyn.carry.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.voxelyn.carry.CarryData;
import net.voxelyn.carry.Carrying;
import net.voxelyn.carry.Settings;
import net.voxelyn.carry.Sizes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Drawing what a player carries, in their arms (third person) and in front of the camera (first person). */
final class CarriedRender {
    private CarriedRender() {}

    private static final Logger LOG = LoggerFactory.getLogger("Voxelyn Carry");

    /**
     * Everything needed to draw one player's load this frame, read from the world in the extract phase.
     *
     * @param block  the carried block as an item model, or null when an entity is carried
     * @param entity the carried entity's render state, or null when a block is carried
     * @param chest  whether the block is a chest (chests face the other way)
     * @param width  how wide the load is, in blocks: how far apart the arms are held
     * @param height how tall the load is, in blocks
     */
    record View(ItemStackRenderState block, EntityRenderState entity, boolean chest, float width, float height) {
        boolean isBlock() {
            return block != null;
        }
    }

    private record CachedEntity(CompoundTag tag, Level level, Entity entity) {}

    /** One stand-in entity per carrying player, remade only when the load changes. Render thread only. */
    private static final Map<UUID, CachedEntity> ENTITIES = new HashMap<>();

    /** Reads what a player carries. Extract phase. Returns null when they carry nothing. */
    static View extract(Player player, float partialTick) {
        CarryData carry = Carrying.get(player);
        if (!carry.isCarrying(CarryData.Type.ENTITY)) {
            ENTITIES.remove(player.getUUID());
        }
        try {
            if (carry.isCarrying(CarryData.Type.BLOCK)) {
                return extractBlock(player, carry);
            }
            if (carry.isCarrying(CarryData.Type.ENTITY)) {
                return extractEntity(player, carry, partialTick);
            }
        } catch (RuntimeException e) {
            // A carried thing that can't be drawn must not take the frame down with it.
            LOG.debug("Could not prepare the load of {} for drawing", player.getName().getString(), e);
        }
        return null;
    }

    private static View extractBlock(Player player, CarryData carry) {
        BlockState state = carry.blockState();
        ItemStackRenderState item = new ItemStackRenderState();
        Minecraft.getInstance().getItemModelResolver().updateForTopItem(item, new ItemStack(displayItem(state.getBlock())),
                ItemDisplayContext.NONE, player.level(), null, 0);
        float width = 1;
        float height = 1;
        VoxelShape shape = state.getShape(player.level(), player.blockPosition());
        if (!shape.isEmpty()) {
            width = (float) Math.abs(shape.bounds().maxX - shape.bounds().minX);
            height = (float) Math.abs(shape.bounds().maxY - shape.bounds().minY);
        }
        return new View(item, null, isChest(state.getBlock()), width, height);
    }

    /** The item a carried block is drawn as. A few blocks have no item of their own. */
    private static Item displayItem(Block block) {
        if (block == Blocks.REDSTONE_WIRE) {
            return Items.REDSTONE;
        }
        if (block == Blocks.BAMBOO_SAPLING) {
            return Items.BAMBOO;
        }
        if (block == Blocks.CANDLE_CAKE) {
            return Items.CAKE;
        }
        return block.asItem();
    }

    private static View extractEntity(Player player, CarryData carry, float partialTick) {
        Entity entity = standIn(player, carry);
        if (entity == null) {
            return null;
        }
        Vec3 at = player.getPosition(partialTick);
        entity.setPos(at.x, at.y, at.z);
        entity.xOld = at.x;
        entity.yOld = at.y;
        entity.zOld = at.z;
        entity.xo = at.x;
        entity.yo = at.y;
        entity.zo = at.z;
        entity.xRotO = 0;
        entity.yRotO = 0;
        entity.setXRot(0);
        entity.setYRot(0);
        entity.setYHeadRot(0);
        if (entity instanceof LivingEntity living) {
            living.yBodyRot = 0;
            living.yBodyRotO = 0;
            living.yHeadRotO = 0;
            living.hurtTime = 0;
        }
        EntityRenderState state = Minecraft.getInstance().getEntityRenderDispatcher().extractEntity(entity, partialTick);
        state.nameTag = null;
        state.scoreText = null;
        state.leashStates = null;
        state.shadowPieces.clear();
        float width = Sizes.width(entity);
        float armWidth = Settings.ROTATE_ENTITIES_SIDEWAYS.getAsBoolean() ? width - (width * width) * 0.35f : width * 0.9f;
        return new View(null, state, false, armWidth, Sizes.height(entity));
    }

    private static Entity standIn(Player player, CarryData carry) {
        CompoundTag tag = carry.entityTag();
        CachedEntity cached = ENTITIES.get(player.getUUID());
        if (cached != null && cached.level() == player.level() && cached.tag().equals(tag)) {
            return cached.entity();
        }
        Optional<Entity> made = carry.createEntity(player.level(), ProblemReporter.DISCARDING);
        if (made.isEmpty()) {
            return null;
        }
        Entity entity = made.get();
        entity.setId(-1);
        ENTITIES.put(player.getUUID(), new CachedEntity(tag, player.level(), entity));
        return entity;
    }

    /** Draws a load in a player's arms. The pose stack is the player renderer's, as a render layer gets it. */
    static void submitThirdPerson(View view, PoseStack pose, SubmitNodeCollector collector, int light, boolean crouching, boolean lyingFlat) {
        pose.pushPose();
        if (view.isBlock()) {
            pose.rotate(Axis.ZN.rotationDegrees(180));
            inArms(pose, crouching, lyingFlat);
            if (Settings.FACE_PLAYER.getAsBoolean() != view.chest()) {
                pose.rotate(Axis.YP.rotationDegrees(180));
            }
            pose.translate(0, -(view.height() - 1f) / 1.2f, 0);
            view.block().submit(pose, collector, light, OverlayTexture.NO_OVERLAY, 0);
        } else {
            float height = view.height();
            float width = entityWidth(view);
            inArms(pose, crouching, lyingFlat);
            pose.rotate(Axis.XP.rotationDegrees(180));
            pose.translate(0, -3.1, -0.65);
            pose.scale(1.666f, 1.666f, 1.666f);
            // Bigger mobs are drawn smaller, so they still fit in the arms.
            float shrink = (10 - Math.min(9.9f, height * width)) * 0.08f;
            pose.scale(shrink, shrink, shrink);
            pose.translate(0.0, height / 2 - height / 4 + 1, Math.max(0.7, width - 0.1));
            if (crouching) {
                pose.translate(0, -0.4, 0);
            }
            if (lyingFlat) {
                pose.rotate(Axis.XN.rotationDegrees(180));
                pose.translate(0, 0.2 * height - 2, -0.5);
            }
            if (Settings.ROTATE_ENTITIES_SIDEWAYS.getAsBoolean()) {
                pose.rotate(Axis.YP.rotationDegrees(90));
            }
            submitEntity(view.entity(), pose, collector, light);
        }
        pose.popPose();
    }

    private static void inArms(PoseStack pose, boolean crouching, boolean lyingFlat) {
        pose.scale(0.6f, 0.6f, 0.6f);
        pose.translate(0, 0, -1.35);
        if (crouching) {
            pose.translate(0, -0.4, 0);
        }
        if (lyingFlat) {
            pose.translate(0, 0, 2.5);
            pose.rotate(Axis.XP.rotationDegrees(90));
        }
        pose.translate(0, -0.5, 0.65);
    }

    /** Draws the local player's load in front of the camera. The pose stack is the hand pass's, in view space. */
    static void submitFirstPerson(View view, PoseStack pose, SubmitNodeCollector collector, int light) {
        pose.pushPose();
        if (view.isBlock()) {
            pose.scale(2.5f, 2.5f, 2.5f);
            pose.translate(0, -0.5, -1);
            if (Settings.FACE_PLAYER.getAsBoolean() != view.chest()) {
                pose.rotate(Axis.YP.rotationDegrees(180));
                pose.rotate(Axis.XN.rotationDegrees(8));
            } else {
                pose.rotate(Axis.XP.rotationDegrees(8));
            }
            view.block().submit(pose, collector, light, OverlayTexture.NO_OVERLAY, 0);
        } else {
            pose.rotate(Axis.YP.rotationDegrees(180));
            pose.scale(0.8f, 0.8f, 0.8f);
            pose.translate(0.0, -view.height() - 0.2, entityWidth(view) * 1.3 + 0.1);
            if (Settings.ROTATE_ENTITIES_SIDEWAYS.getAsBoolean()) {
                pose.rotate(Axis.YP.rotationDegrees(90));
            }
            submitEntity(view.entity(), pose, collector, light);
        }
        pose.popPose();
    }

    private static float entityWidth(View view) {
        return view.entity().boundingBoxWidth;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void submitEntity(EntityRenderState state, PoseStack pose, SubmitNodeCollector collector, int light) {
        try {
            state.lightCoords = light;
            EntityRenderDispatcher dispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
            EntityRenderer renderer = dispatcher.getRenderer(state);
            renderer.submit(state, pose, collector, new CameraRenderState());
        } catch (RuntimeException e) {
            LOG.debug("Could not draw a carried entity", e);
        }
    }

    private static boolean isChest(Block block) {
        return block == Blocks.ENDER_CHEST || block instanceof ChestBlock;
    }
}
