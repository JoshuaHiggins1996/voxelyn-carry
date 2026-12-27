/*
 * Voxelyn Carry, a modified version of Carry On (https://github.com/Tschipp/CarryOn).
 *
 * GNU Lesser General Public License v3
 * Copyright (C) 2024 Tschipp (Carry On, tschipp.carryon.utils.SizeHelper)
 * Modified in 2026 for Voxelyn Carry: reads Voxelyn Carry's settings.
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

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;

/** Entity sizes, measured the same way everywhere. */
public final class Sizes {
    private Sizes() {}

    public static float playerScaleFactor(Player player) {
        if (!Settings.RELATIVE_PLAYER_SCALE.getAsBoolean()) {
            return 1;
        }
        double scale = Math.max(player.getAttributeValue(Attributes.SCALE), 0.001);
        return 1 / (float) scale;
    }

    public static float width(Entity entity) {
        // An entity that has never ticked hasn't worked out its bounding box yet.
        return entity.tickCount == 0 ? entity.getDimensions(entity.getPose()).width() : entity.getBbWidth();
    }

    public static float height(Entity entity) {
        return entity.tickCount == 0 ? entity.getDimensions(entity.getPose()).height() : entity.getBbHeight();
    }

    public static float relativeWidth(Player player, Entity entity) {
        return width(entity) * playerScaleFactor(player);
    }

    public static float relativeHeight(Player player, Entity entity) {
        return height(entity) * playerScaleFactor(player);
    }

    public static float relativeArea(Player player, Entity entity) {
        float factor = playerScaleFactor(player);
        return height(entity) * width(entity) * factor * factor;
    }
}
