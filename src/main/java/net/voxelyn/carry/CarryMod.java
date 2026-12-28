/*
 * Voxelyn Carry, a modified version of Carry On (https://github.com/Tschipp/CarryOn).
 *
 * GNU Lesser General Public License v3
 * Copyright (C) 2024 Tschipp (Carry On, tschipp.carryon.CarryOnCommon, tschipp.carryon.events.CommonEvents (Fabric) and tschipp.carryon.common.command.CommandCarryOn)
 * Modified in 2026 for Voxelyn Carry: wired to Voxelyn's events, attachments, config and permissions instead of Fabric API and Mixin; picking up needs sneaking rather than a separate key.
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

import com.mojang.brigadier.CommandDispatcher;
import java.util.Collection;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.level.gamerules.GameRules;
import net.voxelyn.api.ModContext;
import net.voxelyn.api.ModInitializer;
import net.voxelyn.api.attachment.AttachmentRegistrar;
import net.voxelyn.api.attachment.AttachmentType;
import net.voxelyn.api.attachment.SyncTarget;
import net.voxelyn.api.config.ConfigType;
import net.voxelyn.api.event.BlockEvents;
import net.voxelyn.api.event.EventBus;
import net.voxelyn.api.event.EventPriority;
import net.voxelyn.api.event.EventResult;
import net.voxelyn.api.event.InteractEvents;
import net.voxelyn.api.event.LivingEvents;
import net.voxelyn.api.event.PlayerEvents;
import net.voxelyn.api.event.RegisterCommandsEvent;
import net.voxelyn.api.permission.PermissionDefault;
import net.voxelyn.api.permission.PermissionNode;
import net.voxelyn.api.registry.Ref;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Voxelyn Carry: sneak and right-click with empty hands to pick up a block with its contents or a small mob, carry it,
 * and right-click to put it down. A modified version of Carry On by Tschipp and Purplicious_Cow.
 */
public final class CarryMod implements ModInitializer {
    public static final String ID = "carry";

    private static final Logger LOG = LoggerFactory.getLogger("Voxelyn Carry");
    private static final ProblemReporter PROBLEMS = new ProblemReporter.ScopedCollector(LOG);

    private static final AttachmentRegistrar ATTACHMENTS = AttachmentRegistrar.create(ID);

    /**
     * What each player carries. Saved with the player, sent to them and everyone who can see them, and kept when
     * they respawn (on a death without keepInventory the load has already been put down by then).
     */
    public static final Ref<AttachmentType<?>, AttachmentType<CarryData>> CARRIED = ATTACHMENTS.registerAttachment("carried",
            () -> CarryData.EMPTY,
            b -> b.persistent(CarryData.CODEC).sync(CarryData.STREAM_CODEC, SyncTarget.TRACKING).copyOnDeath());

    public static PermissionNode PICKUP_BLOCK;
    public static PermissionNode PICKUP_ENTITY;
    public static PermissionNode STACK;
    public static PermissionNode BYPASS_LISTS;
    public static PermissionNode BYPASS_LIMITS;
    public static PermissionNode ADMIN;

    static Logger log() {
        return LOG;
    }

    static ProblemReporter problems() {
        return PROBLEMS;
    }

    @Override
    public void onInitialize(ModContext ctx) {
        ATTACHMENTS.register(ctx);
        ctx.registerConfig(ConfigType.SERVER, Settings.SERVER);
        ctx.registerConfig(ConfigType.CLIENT, Settings.CLIENT);

        var permissions = ctx.permissions();
        PICKUP_BLOCK = permissions.node("pickup.block",
                "Pick up blocks. One kind of block: carry.block.<namespace>.<name>, e.g. carry.block.minecraft.spawner", PermissionDefault.EVERYONE);
        PICKUP_ENTITY = permissions.node("pickup.entity",
                "Pick up mobs. One kind of mob: carry.entity.<namespace>.<name>, e.g. carry.entity.minecraft.villager", PermissionDefault.EVERYONE);
        STACK = permissions.node("stack", "Put a carried mob on top of another mob", PermissionDefault.EVERYONE);
        BYPASS_LISTS = permissions.node("bypass.lists", "Pick up blocks and mobs the server's allow and deny lists rule out", PermissionDefault.NOBODY);
        BYPASS_LIMITS = permissions.node("bypass.limits",
                "Pick up hostile mobs, mobs of any size and unbreakable blocks, as creative players can", PermissionDefault.NOBODY);
        ADMIN = permissions.node("admin", "Make players put down or lose what they carry: /carry place, /carry clear", PermissionDefault.OPERATORS);

        EventBus events = ctx.events();
        // LOW: claim and protection mods get to stop the click first.
        events.listen(InteractEvents.UseBlock.class, EventPriority.LOW, CarryMod::onUseBlock);
        events.listen(InteractEvents.UseEntity.class, EventPriority.LOW, CarryMod::onUseEntity);
        events.listen(InteractEvents.AttackBlock.class, e -> {
            if (handsFull(e.player())) e.cancel();
        });
        events.listen(InteractEvents.AttackEntity.class, e -> {
            if (handsFull(e.player())) e.cancel();
        });
        events.listen(BlockEvents.Break.class, e -> {
            if (e.player() instanceof ServerPlayer player && handsFull(player)) e.cancel();
        });
        events.listen(LivingEvents.Damaged.class, e -> {
            // Suffocating always puts the load down: the player can't dig themselves out while carrying.
            if (e.entity() instanceof ServerPlayer player && Carrying.get(player).isCarrying()
                    && (Settings.DROP_CARRIED_WHEN_HIT.getAsBoolean() || e.source().is(DamageTypes.IN_WALL))) {
                Placement.placeCarried(player);
            }
        });
        events.listen(LivingEvents.Death.class, EventPriority.LOW, e -> {
            if (!e.isCancelled() && e.entity() instanceof ServerPlayer player && Carrying.get(player).isCarrying()
                    && !e.level().getGameRules().get(GameRules.KEEP_INVENTORY)) {
                Placement.placeCarried(player);
            }
        });
        events.listen(PlayerEvents.Tick.class, e -> Carrying.tick(e.player()));
        events.listen(PlayerEvents.Left.class, e -> Carrying.forget(e.player()));
        events.listen(RegisterCommandsEvent.class, e -> registerCommands(e.dispatcher()));
    }

    private static boolean handsFull(ServerPlayer player) {
        return !Settings.HIT_WHILE_CARRYING.getAsBoolean() && Carrying.get(player).isCarrying();
    }

    private static void onUseBlock(InteractEvents.UseBlock e) {
        if (e.isCancelled()) {
            return;
        }
        ServerPlayer player = e.player();
        CarryData carry = Carrying.get(player);
        if (!carry.isCarrying()) {
            // Another mod said the block must not react to this click (DENY), or that the block needs it for itself
            // (ALLOW, e.g. the label frame on Voxelyn Homely's tubs): leave it where it is.
            if (e.hand() != InteractionHand.MAIN_HAND || e.blockResult() != EventResult.DEFAULT) {
                return;
            }
            if (Pickup.tryPickUpBlock(player, e.hit().getBlockPos(), e.level())) {
                e.cancelWith(InteractionResult.SUCCESS);
            }
            return;
        }
        // Carrying: the click puts the load down or does nothing. It never reaches the block (no opening chests).
        boolean placed = false;
        if (e.hand() == InteractionHand.MAIN_HAND) {
            placed = carry.isCarrying(CarryData.Type.BLOCK)
                    ? Placement.tryPlaceBlock(player, e.hit().getBlockPos(), e.hit().getDirection())
                    : Placement.tryPlaceEntity(player, e.hit().getBlockPos(), e.hit().getDirection());
        }
        if (placed) {
            e.cancelWith(InteractionResult.SUCCESS);
        } else {
            e.cancel();
        }
    }

    private static void onUseEntity(InteractEvents.UseEntity e) {
        if (e.isCancelled() || e.hand() != InteractionHand.MAIN_HAND) {
            return;
        }
        ServerPlayer player = e.player();
        CarryData carry = Carrying.get(player);
        if (!carry.isCarrying()) {
            if (Pickup.tryPickupEntity(player, e.target())) {
                e.cancelWith(InteractionResult.SUCCESS);
            }
        } else if (carry.isCarrying(CarryData.Type.ENTITY)) {
            Placement.tryStackEntity(player, e.target());
            e.cancelWith(InteractionResult.SUCCESS);
        }
    }

    private static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("carry").requires(ADMIN.require())
                .then(Commands.literal("place")
                        .executes(c -> place(c.getSource(), List.of(c.getSource().getPlayerOrException())))
                        .then(Commands.argument("targets", EntityArgument.players())
                                .executes(c -> place(c.getSource(), EntityArgument.getPlayers(c, "targets")))))
                .then(Commands.literal("clear")
                        .executes(c -> clear(c.getSource(), List.of(c.getSource().getPlayerOrException())))
                        .then(Commands.argument("targets", EntityArgument.players())
                                .executes(c -> clear(c.getSource(), EntityArgument.getPlayers(c, "targets")))))
                .then(Commands.literal("info")
                        .then(Commands.argument("target", EntityArgument.player())
                                .executes(c -> info(c.getSource(), EntityArgument.getPlayer(c, "target"))))));
    }

    private static int place(CommandSourceStack source, Collection<ServerPlayer> players) {
        int count = 0;
        for (ServerPlayer player : players) {
            if (Carrying.get(player).isCarrying()) {
                Placement.placeCarried(player);
                count++;
            }
        }
        int n = count;
        source.sendSuccess(() -> Component.literal(n == 1 ? "1 player put down what they carried" : n + " players put down what they carried"), true);
        return count;
    }

    private static int clear(CommandSourceStack source, Collection<ServerPlayer> players) {
        int count = 0;
        for (ServerPlayer player : players) {
            if (Carrying.get(player).isCarrying()) {
                Carrying.clear(player);
                count++;
            }
        }
        int n = count;
        source.sendSuccess(() -> Component.literal(n == 1 ? "Deleted what 1 player carried" : "Deleted what " + n + " players carried"), true);
        return count;
    }

    private static int info(CommandSourceStack source, ServerPlayer player) {
        CarryData carry = Carrying.get(player);
        String name = player.getName().getString();
        String text = switch (carry.type()) {
            case NONE -> name + " carries nothing";
            case BLOCK -> name + " carries a " + net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(carry.blockState().getBlock()) + (carry.hasBlockEntity() ? " with its contents" : "")
                    + ", slowness level " + carry.slowLevel();
            case ENTITY -> name + " carries a " + carry.entityTag().getStringOr("id", "unknown entity") + ", slowness level " + carry.slowLevel();
        };
        source.sendSuccess(() -> Component.literal(text), false);
        return carry.isCarrying() ? 1 : 0;
    }
}
