/*
 * Voxelyn Carry, a modified version of Carry On (https://github.com/Tschipp/CarryOn).
 *
 * GNU Lesser General Public License v3
 * Copyright (C) 2024 Tschipp (Carry On, tschipp.carryon.CarryOnCommonClient, tschipp.carryon.events.ClientEvents (Fabric) and the mixins HumanoidModelMixin, ItemInHandRendererMixin, ScreenMixin, EntityRendererMixin and AvatarRendererMixin)
 * Modified in 2026 for Voxelyn Carry: done with Voxelyn's client events and rendering hooks instead of Mixin; no carry key (sneaking picks up).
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

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.voxelyn.api.client.ClientContext;
import net.voxelyn.api.client.ClientEvents;
import net.voxelyn.api.client.ClientModInitializer;
import net.voxelyn.api.client.camera.CameraEvents;
import net.voxelyn.api.client.input.InputEvents;
import net.voxelyn.api.client.render.RenderStateKey;
import net.voxelyn.api.client.render.entity.ModelPoseEvents;
import net.voxelyn.api.client.screen.ScreenEvents;
import net.voxelyn.carry.CarryData;
import net.voxelyn.carry.CarryMod;
import net.voxelyn.carry.Carrying;
import net.voxelyn.carry.Settings;

/** The client half: showing what players carry, and keeping the carrier's hands out of use. */
public final class CarryClient implements ClientModInitializer {
    /** What a player carries, on their render state for this frame. Null when they carry nothing. */
    static RenderStateKey<CarriedRender.View> VIEW;

    @Override
    public void onInitializeClient(ClientContext ctx) {
        var rendering = ctx.entityRendering();
        VIEW = rendering.renderStateKey(Identifier.fromNamespaceAndPath(CarryMod.ID, "carried"));
        rendering.renderStateData(VIEW, Player.class, CarriedRender::extract);
        rendering.playerRenderLayer(CarriedLayer::new);

        // Third person: the arms reach forward around the load. A pure function of the render state, as the event asks.
        ctx.events().listen(ModelPoseEvents.Posed.class, e -> {
            HumanoidModel<?> model = e.humanoid();
            if (model == null || !(e.state() instanceof AvatarRenderState state)) {
                return;
            }
            CarriedRender.View view = VIEW.get(state);
            if (view == null || !Settings.RENDER_ARMS.getAsBoolean() || state.isVisuallySwimming || state.isFallFlying) {
                return;
            }
            float x = 1.0f + (state.isCrouching ? 0.2f : 0.0f) + (view.isBlock() ? 0.0f : 0.3f);
            float z = 0.05f;
            float spread = Math.min((view.width() - 1) / 1.5f, 0.2f);
            model.rightArm.xRot = -x;
            model.rightArm.yRot = spread;
            model.rightArm.zRot = -z;
            model.leftArm.xRot = -x;
            model.leftArm.yRot = -spread;
            model.leftArm.zRot = z;
        });

        // First person: the load takes the place of both hands.
        ctx.events().listen(CameraEvents.RenderHand.class, e -> {
            LocalPlayer player = Minecraft.getInstance().player;
            if (player == null || !Carrying.get(player).isCarrying()) {
                return;
            }
            e.cancel();
            if (e.hand() == InteractionHand.MAIN_HAND) {
                CarriedRender.View view = CarriedRender.extract(player, e.partialTick());
                if (view != null) {
                    CarriedRender.submitFirstPerson(view, e.poseStack(), e.collector(), e.lightCoords());
                }
            }
        });

        // The hands are full: the hotbar stays where it was, no inventory screens, no pick block.
        ctx.events().listen(ClientEvents.TickEnd.class, e -> {
            LocalPlayer player = e.minecraft().player;
            if (player == null) {
                return;
            }
            CarryData carry = Carrying.get(player);
            if (carry.isCarrying() && player.getInventory().getSelectedSlot() != carry.slot()) {
                player.getInventory().setSelectedSlot(carry.slot());
            }
        });
        ctx.events().listen(ScreenEvents.Opening.class, e -> {
            LocalPlayer player = Minecraft.getInstance().player;
            if (e.requested() instanceof AbstractContainerScreen<?> && player != null && Carrying.get(player).isCarrying()) {
                e.cancel();
            }
        });
        ctx.events().listen(InputEvents.PickBlock.class, e -> {
            LocalPlayer player = Minecraft.getInstance().player;
            if (player != null && Carrying.get(player).isCarrying()) {
                e.cancel();
            }
        });
    }
}
