/*
 * Voxelyn Carry, a modified version of Carry On (https://github.com/Tschipp/CarryOn).
 *
 * GNU Lesser General Public License v3
 * Copyright (C) 2024 Tschipp (Carry On, tschipp.carryon.common.config.CarryConfig)
 * Modified in 2026 for Voxelyn Carry: rebuilt on Voxelyn's ConfigSpec; deny and allow lists cut down to vanilla entries; script, model override and custom pickup condition settings left out.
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

import java.util.List;
import net.voxelyn.api.config.ConfigSpec;

/**
 * The mod's settings. {@link #SERVER} is gameplay, saved per world in {@code serverconfig/carry-server.toml};
 * {@link #CLIENT} is how carried things look on this player's screen, in {@code config/carry-client.toml}.
 */
public final class Settings {
    private Settings() {}

    public static final ConfigSpec SERVER;
    public static final ConfigSpec CLIENT;

    public static final ConfigSpec.DoubleValue REACH_LIMIT;
    public static final ConfigSpec.BooleanValue SCALE_DISTANCE;
    public static final ConfigSpec.BooleanValue PICKUP_ALL_BLOCKS;
    public static final ConfigSpec.BooleanValue PICKUP_UNBREAKABLE_BLOCKS;
    public static final ConfigSpec.BooleanValue PICKUP_HOSTILE_MOBS;
    public static final ConfigSpec.BooleanValue ALLOW_BABIES;
    public static final ConfigSpec.DoubleValue MAX_ENTITY_WIDTH;
    public static final ConfigSpec.DoubleValue MAX_ENTITY_HEIGHT;
    public static final ConfigSpec.BooleanValue RELATIVE_PLAYER_SCALE;

    public static final ConfigSpec.BooleanValue HEAVY_BLOCKS;
    public static final ConfigSpec.BooleanValue HEAVY_ENTITIES;
    public static final ConfigSpec.DoubleValue BLOCK_SLOWNESS_MULTIPLIER;
    public static final ConfigSpec.DoubleValue ENTITY_SLOWNESS_MULTIPLIER;
    public static final ConfigSpec.BooleanValue SLOWNESS_IN_CREATIVE;

    public static final ConfigSpec.BooleanValue HIT_WHILE_CARRYING;
    public static final ConfigSpec.BooleanValue DROP_CARRIED_WHEN_HIT;

    public static final ConfigSpec.BooleanValue STACKABLE_ENTITIES;
    public static final ConfigSpec.IntValue MAX_ENTITY_STACK_LIMIT;
    public static final ConfigSpec.BooleanValue ENTITY_SIZE_MATTERS_STACKING;

    public static final ConfigSpec.BooleanValue USE_ALLOW_LIST_BLOCKS;
    public static final ConfigSpec.BooleanValue USE_ALLOW_LIST_ENTITIES;
    public static final ConfigSpec.BooleanValue USE_ALLOW_LIST_STACKING;
    public static final ConfigSpec.ListValue<String> DENIED_BLOCKS;
    public static final ConfigSpec.ListValue<String> DENIED_ENTITIES;
    public static final ConfigSpec.ListValue<String> DENIED_STACKING;
    public static final ConfigSpec.ListValue<String> ALLOWED_BLOCKS;
    public static final ConfigSpec.ListValue<String> ALLOWED_ENTITIES;
    public static final ConfigSpec.ListValue<String> ALLOWED_STACKING;

    public static final ConfigSpec.ListValue<String> PLACEMENT_STATE_EXCEPTIONS;

    public static final ConfigSpec.BooleanValue FACE_PLAYER;
    public static final ConfigSpec.BooleanValue ROTATE_ENTITIES_SIDEWAYS;
    public static final ConfigSpec.BooleanValue RENDER_ARMS;

    private static final String LIST_FORMAT = " Each entry is an id (minecraft:chest), an id with * wildcards (minecraft:*_bed)"
            + " or a tag (#c:relocation_not_supported).";

    static {
        var b = new ConfigSpec.Builder();
        b.push("pickup");
        REACH_LIMIT = b.comment("How far away, in blocks, a block or mob can be picked up from. 0 is as far as the player can click.")
                .defineInRange("reachLimit", 0.0, 0.0, 64.0);
        SCALE_DISTANCE = b.comment("The pick-up distance grows and shrinks with the player's reach.")
                .define("scaleDistance", true);
        PICKUP_ALL_BLOCKS = b.comment("Any block can be picked up, not only blocks that hold data (chests, furnaces, spawners). The lists still apply.")
                .define("pickupAllBlocks", false);
        PICKUP_UNBREAKABLE_BLOCKS = b.comment("Survival players can pick up unbreakable blocks. Creative players always can.")
                .define("pickupUnbreakableBlocks", false);
        PICKUP_HOSTILE_MOBS = b.comment("Survival players can pick up hostile mobs.")
                .define("pickupHostileMobs", false);
        ALLOW_BABIES = b.comment("Baby animals can be carried even when the grown animal is denied.")
                .define("allowBabies", false);
        MAX_ENTITY_WIDTH = b.comment("The widest mob a survival player can pick up, in blocks.")
                .defineInRange("maxEntityWidth", 1.5, 0.0, 10.0);
        MAX_ENTITY_HEIGHT = b.comment("The tallest mob a survival player can pick up, in blocks.")
                .defineInRange("maxEntityHeight", 2.5, 0.0, 10.0);
        RELATIVE_PLAYER_SCALE = b.comment("A mob's size is measured against the player's own scale.")
                .define("relativePlayerScale", true);
        b.pop();

        b.push("weight");
        HEAVY_BLOCKS = b.comment("Blocks holding more data (fuller chests) slow the player more.")
                .define("heavyBlocks", true);
        HEAVY_ENTITIES = b.comment("Bigger mobs slow the player more.")
                .define("heavyEntities", true);
        BLOCK_SLOWNESS_MULTIPLIER = b.comment("Multiplies how much a carried block slows the player.")
                .defineInRange("blockSlownessMultiplier", 1.0, 0.0, 10.0);
        ENTITY_SLOWNESS_MULTIPLIER = b.comment("Multiplies how much a carried mob slows the player.")
                .defineInRange("entitySlownessMultiplier", 1.0, 0.0, 10.0);
        SLOWNESS_IN_CREATIVE = b.comment("Creative players are slowed too.")
                .define("slownessInCreative", true);
        b.pop();

        b.push("carrying");
        HIT_WHILE_CARRYING = b.comment("Players can break blocks and attack while carrying.")
                .define("hitWhileCarrying", false);
        DROP_CARRIED_WHEN_HIT = b.comment("A player who takes damage puts down what they carry. (Suffocating in a wall always does.)")
                .define("dropCarriedWhenHit", false);
        b.pop();

        b.push("stacking");
        STACKABLE_ENTITIES = b.comment("A carried mob can be put on top of another mob.")
                .define("stackableEntities", true);
        MAX_ENTITY_STACK_LIMIT = b.comment("How many mobs can sit on top of each other.")
                .defineInRange("maxEntityStackLimit", 10, 1, 64);
        ENTITY_SIZE_MATTERS_STACKING = b.comment("A mob can't be put on top of a smaller mob.")
                .define("entitySizeMattersStacking", true);
        b.pop();

        b.push("lists");
        USE_ALLOW_LIST_BLOCKS = b.comment("Only blocks on allowedBlocks can be picked up, instead of everything not on deniedBlocks.")
                .define("useAllowListBlocks", false);
        USE_ALLOW_LIST_ENTITIES = b.comment("Only mobs on allowedEntities can be picked up, instead of everything not on deniedEntities.")
                .define("useAllowListEntities", false);
        USE_ALLOW_LIST_STACKING = b.comment("Mobs can only be stacked on mobs on allowedStacking, instead of everything not on deniedStacking.")
                .define("useAllowListStacking", false);
        DENIED_BLOCKS = b.comment("Blocks that can't be picked up. The block tag #carry:deny is always included." + LIST_FORMAT)
                .defineList("deniedBlocks", List.of(
                        "#c:relocation_not_supported",
                        "minecraft:end_portal", "minecraft:end_gateway", "minecraft:nether_portal", "minecraft:piston_head",
                        "minecraft:moving_piston", "minecraft:tall_grass", "minecraft:large_fern", "minecraft:peony",
                        "minecraft:rose_bush", "minecraft:lilac", "minecraft:sunflower", "minecraft:tall_seagrass",
                        "minecraft:*_bed", "minecraft:*_door", "minecraft:big_dripleaf_stem", "minecraft:lily_pad",
                        "minecraft:cake"));
        DENIED_ENTITIES = b.comment("Mobs and other entities that can't be picked up. The entity tag #carry:deny is always included." + LIST_FORMAT)
                .defineList("deniedEntities", List.of(
                        "#c:capturing_not_supported", "#c:teleporting_not_supported",
                        "minecraft:player", "minecraft:end_crystal", "minecraft:ender_dragon", "minecraft:ghast",
                        "minecraft:fireball", "minecraft:small_fireball", "minecraft:wither_skull", "minecraft:shulker",
                        "minecraft:leash_knot", "minecraft:armor_stand", "minecraft:dragon_fireball", "minecraft:item_frame",
                        "minecraft:painting", "minecraft:shulker_bullet", "minecraft:evoker_fangs",
                        "minecraft:glow_item_frame", "minecraft:tnt", "minecraft:trident", "minecraft:arrow",
                        "minecraft:spectral_arrow", "minecraft:interaction", "minecraft:marker", "minecraft:block_display",
                        "minecraft:item_display", "minecraft:text_display", "minecraft:item", "minecraft:experience_orb"));
        DENIED_STACKING = b.comment("Mobs that nothing can be stacked on. The entity tag #carry:stack_deny is always included." + LIST_FORMAT)
                .defineList("deniedStacking", List.of("minecraft:horse", "minecraft:ender_dragon"));
        ALLOWED_BLOCKS = b.comment("Blocks that can be picked up when useAllowListBlocks is on. The block tag #carry:allow is always included." + LIST_FORMAT)
                .defineList("allowedBlocks", List.of());
        ALLOWED_ENTITIES = b.comment("Mobs that can be picked up when useAllowListEntities is on. The entity tag #carry:allow is always included." + LIST_FORMAT)
                .defineList("allowedEntities", List.of());
        ALLOWED_STACKING = b.comment("Mobs that can have others stacked on them when useAllowListStacking is on. The entity tag #carry:stack_allow is always included." + LIST_FORMAT)
                .defineList("allowedStacking", List.of());
        b.pop();

        b.push("placement");
        PLACEMENT_STATE_EXCEPTIONS = b.comment("A block is put down in the state it was picked up in, except for the way it faces."
                        + " Properties listed here are also worked out again where the block is put down (so chests join up and"
                        + " signs turn). Format: modid:block[property,property]. One entry covers every block that uses the same"
                        + " property.")
                .defineList("placementStateExceptions", List.of(
                        "minecraft:chest[type]", "minecraft:stone_button[face]", "minecraft:vine[north,east,south,west,up]",
                        "minecraft:creeper_head[rotation]", "minecraft:glow_lichen[north,east,south,west,up,down]",
                        "minecraft:oak_sign[rotation]", "minecraft:oak_trapdoor[half]"));
        b.pop();
        SERVER = b.build();

        var c = new ConfigSpec.Builder();
        FACE_PLAYER = c.comment("The front of a carried block faces you instead of facing away. (Chests are the other way round.)")
                .define("facePlayer", false);
        ROTATE_ENTITIES_SIDEWAYS = c.comment("Carried mobs are held sideways.")
                .define("rotateEntitiesSideways", false);
        RENDER_ARMS = c.comment("Players' arms reach forward to hold what they carry. Turn off if another mod that changes the player model looks wrong.")
                .define("renderArms", true);
        CLIENT = c.build();
    }
}
