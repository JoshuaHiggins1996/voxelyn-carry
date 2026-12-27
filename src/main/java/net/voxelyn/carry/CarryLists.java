/*
 * Voxelyn Carry, a modified version of Carry On (https://github.com/Tschipp/CarryOn).
 *
 * GNU Lesser General Public License v3
 * Copyright (C) 2024 Tschipp (Carry On, tschipp.carryon.common.config.ListHandler and tschipp.carryon.utils.StringHelper)
 * Modified in 2026 for Voxelyn Carry: entries are matched when asked instead of being expanded into sets on reload; other mods add to the lists through tags.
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

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

/** The allow and deny lists: the server settings plus the mod's tags. */
public final class CarryLists {
    private CarryLists() {}

    private static List<String> cachedExceptionEntries;
    private static Set<Property<?>> cachedExceptions = Set.of();

    /** Whether the lists let this block be picked up. */
    public static boolean isPermitted(BlockState state) {
        if (Settings.USE_ALLOW_LIST_BLOCKS.getAsBoolean()) {
            return matchesBlock(state, Settings.ALLOWED_BLOCKS.get(), "allow");
        }
        return !matchesBlock(state, Settings.DENIED_BLOCKS.get(), "deny");
    }

    /** Whether the lists let this entity be picked up. */
    public static boolean isPermitted(Entity entity) {
        if (Settings.USE_ALLOW_LIST_ENTITIES.getAsBoolean()) {
            return matchesEntity(entity, Settings.ALLOWED_ENTITIES.get(), "allow");
        }
        return !matchesEntity(entity, Settings.DENIED_ENTITIES.get(), "deny");
    }

    /** Whether the lists let something be stacked on this entity. */
    public static boolean isStackingPermitted(Entity entity) {
        if (Settings.USE_ALLOW_LIST_STACKING.getAsBoolean()) {
            return matchesEntity(entity, Settings.ALLOWED_STACKING.get(), "stack_allow");
        }
        return !matchesEntity(entity, Settings.DENIED_STACKING.get(), "stack_deny");
    }

    /** Whether a block-state property is worked out again where the block is put down. */
    public static boolean isPropertyException(Property<?> property) {
        List<String> entries = Settings.PLACEMENT_STATE_EXCEPTIONS.get();
        if (entries != cachedExceptionEntries) {
            cachedExceptions = parseExceptions(entries);
            cachedExceptionEntries = entries;
        }
        return cachedExceptions.contains(property);
    }

    private static boolean matchesBlock(BlockState state, List<String> entries, String ownTag) {
        String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        Predicate<Identifier> inTag = tag -> state.is(TagKey.create(Registries.BLOCK, tag));
        return inTag.test(Identifier.fromNamespaceAndPath(CarryMod.ID, ownTag)) || matchesAny(id, entries, inTag);
    }

    private static boolean matchesEntity(Entity entity, List<String> entries, String ownTag) {
        EntityType<?> type = entity.getType();
        String id = BuiltInRegistries.ENTITY_TYPE.getKey(type).toString();
        Predicate<Identifier> inTag = tag -> entity.typeHolder().is(TagKey.create(Registries.ENTITY_TYPE, tag));
        return inTag.test(Identifier.fromNamespaceAndPath(CarryMod.ID, ownTag)) || matchesAny(id, entries, inTag);
    }

    static boolean matchesAny(String id, List<String> entries, Predicate<Identifier> inTag) {
        for (String entry : entries) {
            if (entry.startsWith("#")) {
                Identifier tag = Identifier.tryParse(entry.substring(1));
                if (tag != null && inTag.test(tag)) {
                    return true;
                }
            } else if (entry.indexOf('*') >= 0) {
                if (matchesWildcards(id, entry)) {
                    return true;
                }
            } else if (entry.equals(id)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether an id matches an entry with {@code *} wildcards. As in Carry On, the pieces between the stars only have
     * to appear in order: {@code minecraft:*_bed} matches {@code minecraft:red_bed}.
     */
    static boolean matchesWildcards(String id, String entry) {
        String rest = id;
        for (String piece : entry.split("\\*")) {
            int at = rest.indexOf(piece);
            if (at < 0) {
                return false;
            }
            rest = rest.substring(at + piece.length());
        }
        return true;
    }

    private static Set<Property<?>> parseExceptions(List<String> entries) {
        Set<Property<?>> out = new HashSet<>();
        for (String entry : entries) {
            int open = entry.indexOf('[');
            int close = entry.indexOf(']');
            if (open < 0 || close < open) {
                continue;
            }
            Identifier id = Identifier.tryParse(entry.substring(0, open));
            if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) {
                continue;
            }
            Block block = BuiltInRegistries.BLOCK.getValue(id);
            for (String name : entry.substring(open + 1, close).split(",")) {
                for (Property<?> property : block.defaultBlockState().getProperties()) {
                    if (property.getName().equals(name.trim())) {
                        out.add(property);
                    }
                }
            }
        }
        return out;
    }
}
