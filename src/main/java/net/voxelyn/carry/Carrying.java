/*
 * Voxelyn Carry, a modified version of Carry On (https://github.com/Tschipp/CarryOn).
 *
 * GNU Lesser General Public License v3
 * Copyright (C) 2024 Tschipp (Carry On, tschipp.carryon.common.carry.CarryOnDataManager, tschipp.carryon.CarryOnCommon and tschipp.carryon.mixin.InventoryMixin)
 * Modified in 2026 for Voxelyn Carry: the carried state is a Voxelyn attachment (saved, synced, kept on respawn); the hotbar slot and the empty hands are kept from the server each tick instead of with Mixins; the slowdown is a movement speed modifier.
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

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Prediction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.voxelyn.api.attachment.Attachments;

/** Each player's carried state, and what carrying does to them every tick. */
public final class Carrying {
    private Carrying() {}

    /** The movement speed modifier a load puts on its carrier. */
    public static final Identifier SLOW_ID = Identifier.fromNamespaceAndPath(CarryMod.ID, "carrying");

    /** How much one slowness level takes off the carrier's speed: the same as one level of the Slowness effect. */
    private static final double SLOW_PER_LEVEL = 0.15;

    /** The game tick of each player's last pick-up or put-down, so one click can't do both. Server thread only in practice. */
    private static final Map<UUID, Integer> LAST_ACTION = new ConcurrentHashMap<>();

    /** What a player carries. Works on both sides: clients have the synced copy without block entity data. */
    public static CarryData get(Player player) {
        return Attachments.of(player).get(CarryMod.CARRIED).orElse(CarryData.EMPTY);
    }

    /** Sets what a player carries. Server side. */
    public static void set(ServerPlayer player, CarryData data) {
        if (data.isCarrying()) {
            Attachments.of(player).set(CarryMod.CARRIED, data);
        } else {
            Attachments.of(player).remove(CarryMod.CARRIED);
        }
        LAST_ACTION.put(player.getUUID(), player.tickCount);
        applySlowdown(player, data);
    }

    /** The player carries nothing from now on. The load is gone: put it down first if it should survive. */
    public static void clear(ServerPlayer player) {
        set(player, CarryData.EMPTY);
    }

    static boolean actedThisTick(ServerPlayer player) {
        Integer tick = LAST_ACTION.get(player.getUUID());
        return tick != null && tick == player.tickCount;
    }

    static void forget(ServerPlayer player) {
        LAST_ACTION.remove(player.getUUID());
    }

    /** Runs every tick for every player. */
    static void tick(ServerPlayer player) {
        CarryData carry = get(player);
        applySlowdown(player, carry);
        if (!carry.isCarrying()) {
            return;
        }
        // The hands are full: the selected slot stays where it was, and nothing may sit in either hand.
        Inventory inventory = player.getInventory();
        int slot = Math.clamp(carry.slot(), 0, Inventory.getSelectionSize() - 1);
        if (inventory.getSelectedSlot() != slot) {
            inventory.setSelectedSlot(slot);
            player.connection.send(new ClientboundSetHeldSlotPacket(slot));
        }
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack held = player.getItemInHand(hand);
            if (!held.isEmpty()) {
                player.setItemInHand(hand, ItemStack.EMPTY);
                if (!storeAwayFromHands(inventory, held, slot)) {
                    player.drop(held, false, Prediction.SERVER_ONLY);
                }
            }
        }
    }

    private static boolean storeAwayFromHands(Inventory inventory, ItemStack stack, int selected) {
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
            if (i != selected && inventory.getItem(i).isEmpty()) {
                inventory.setItem(i, stack);
                return true;
            }
        }
        return false;
    }

    private static void applySlowdown(ServerPlayer player, CarryData carry) {
        AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed == null) {
            return;
        }
        double amount = 0;
        if (carry.isCarrying() && (!player.gameMode.isCreative() || Settings.SLOWNESS_IN_CREATIVE.getAsBoolean())) {
            amount = -Math.min(0.9, SLOW_PER_LEVEL * (carry.slowLevel() + 1));
        }
        AttributeModifier current = speed.getModifier(SLOW_ID);
        if (amount == 0) {
            if (current != null) {
                speed.removeModifier(SLOW_ID);
            }
        } else if (current == null || current.amount() != amount) {
            speed.addOrUpdateTransientModifier(new AttributeModifier(SLOW_ID, amount, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }
}
