/*
 * Voxelyn Carry game tests. Written for Voxelyn Carry in 2026; not taken from Carry On.
 * Licensed under the GNU Lesser General Public License v3, like the rest of the mod (see COPYING.LESSER).
 */
package net.voxelyn.carry;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.vehicle.minecart.MinecartCommandBlock;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.voxelyn.api.event.EventBus;
import net.voxelyn.api.event.EventResult;
import net.voxelyn.api.event.InteractEvents;
import net.voxelyn.api.gametest.GameTestInitializer;
import net.voxelyn.api.gametest.GameTestOptions;
import net.voxelyn.api.gametest.GameTests;
import net.voxelyn.api.world.Protection;

/**
 * Server-side tests of picking up and putting down, run through the same clicks a real player makes
 * ({@code ServerPlayerGameMode.useItemOn}, {@code Player.interactOn}), so the platform's interact events and the
 * mod's listeners are part of what is tested. Run with {@code gradlew runGameTest}.
 */
public final class CarryGameTests implements GameTestInitializer {
    private static final Consumer<GameTestOptions> ROOM = o -> o.emptyStructure(7, 4, 7).maxTicks(60);
    private static final BlockPos CHEST = new BlockPos(2, 1, 1);
    private static final BlockPos STAND = new BlockPos(2, 1, 2);
    private static final BlockPos TARGET_FLOOR = new BlockPos(3, 0, 3);
    private static final BlockPos TARGET = TARGET_FLOOR.above();
    private static final Block RED_BED = Blocks.BED.red();

    @Override
    public void registerTests(GameTests tests) {
        // The headline: a chest is picked up and put down somewhere else with its contents, and nothing spills.
        tests.test("chest_keeps_contents", ROOM, helper -> {
            ServerPlayer player = player(helper, true);
            fillChest(helper, CHEST);

            InteractionResult picked = use(helper, player, CHEST, Direction.UP);
            helper.assertTrue(picked.consumesAction(), "sneak + right-click on a chest should be handled, got " + picked);
            helper.assertBlockPresent(Blocks.AIR, CHEST);
            helper.assertEntityNotPresent(EntityTypes.ITEM);
            CarryData carry = Carrying.get(player);
            helper.assertTrue(carry.isCarrying(CarryData.Type.BLOCK), "the player should carry a block, carries " + carry.type());
            helper.assertTrue(carry.blockState().is(Blocks.CHEST), "the carried block should be a chest");
            helper.assertTrue(carry.hasBlockEntity(), "the chest's contents should be carried with it");
            helper.assertTrue(player.getAttribute(Attributes.MOVEMENT_SPEED).hasModifier(Carrying.SLOW_ID), "carrying should slow the player");
            helper.assertTrue(player.getAttributeValue(Attributes.MOVEMENT_SPEED) < player.getAttributeBaseValue(Attributes.MOVEMENT_SPEED),
                    "the player's speed should be lower while carrying");

            // One click can't pick up and put down in the same tick.
            InteractionResult sameTick = use(helper, player, TARGET_FLOOR, Direction.UP);
            helper.assertTrue(!sameTick.consumesAction() && Carrying.get(player).isCarrying(), "a second click in the same tick should do nothing");

            player.tickCount++;
            InteractionResult placed = use(helper, player, TARGET_FLOOR, Direction.UP);
            helper.assertTrue(placed.consumesAction(), "right-click while carrying should put the chest down, got " + placed);
            helper.assertBlockPresent(Blocks.CHEST, TARGET);
            ChestBlockEntity chest = helper.getBlockEntity(TARGET, ChestBlockEntity.class);
            helper.assertTrue(chest.getItem(5).is(Items.DIAMOND) && chest.getItem(5).getCount() == 7, "slot 5 should hold 7 diamonds, holds " + chest.getItem(5));
            helper.assertTrue(chest.getItem(26).is(Items.OAK_LOG) && chest.getItem(26).getCount() == 64, "slot 26 should hold 64 oak logs, holds " + chest.getItem(26));
            helper.assertTrue(chest.getItem(0).isEmpty(), "slot 0 should still be empty");
            helper.assertTrue("Treasure".equals(chest.getName().getString()), "the chest's custom name should survive, is " + chest.getName().getString());
            helper.assertTrue(!Carrying.get(player).isCarrying(), "the player should carry nothing after putting it down");
            helper.assertTrue(!player.getAttribute(Attributes.MOVEMENT_SPEED).hasModifier(Carrying.SLOW_ID), "the slowdown should end");
            helper.assertEntityNotPresent(EntityTypes.ITEM);
            done(helper, player);
        });

        // While carrying, a click on a container puts the load down next to it instead of opening it.
        tests.test("carrying_never_opens_containers", ROOM, helper -> {
            ServerPlayer player = player(helper, true);
            fillChest(helper, CHEST);
            BlockPos other = new BlockPos(4, 1, 1);
            helper.setBlock(other, Blocks.BARREL);
            use(helper, player, CHEST, Direction.UP);
            player.tickCount++;
            use(helper, player, other, Direction.UP);
            helper.assertTrue(player.containerMenu == player.inventoryMenu, "the barrel must not open while carrying");
            helper.assertBlockPresent(Blocks.CHEST, other.above());
            helper.assertTrue(!Carrying.get(player).isCarrying(), "the chest should have been put down on the barrel");
            done(helper, player);
        });

        tests.test("standing_click_does_not_pick_up", ROOM, helper -> {
            ServerPlayer player = player(helper, false);
            fillChest(helper, CHEST);
            use(helper, player, CHEST, Direction.UP);
            helper.assertBlockPresent(Blocks.CHEST, CHEST);
            helper.assertTrue(!Carrying.get(player).isCarrying(), "a click without sneaking must not pick the chest up");
            player.closeContainer();
            done(helper, player);
        });

        tests.test("full_hands_do_not_pick_up", ROOM, helper -> {
            ServerPlayer player = player(helper, true);
            fillChest(helper, CHEST);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
            use(helper, player, CHEST, Direction.UP);
            helper.assertBlockPresent(Blocks.CHEST, CHEST);
            helper.assertTrue(!Carrying.get(player).isCarrying(), "a player holding an item must not pick the chest up");
            done(helper, player);
        });

        // Plain blocks stay put unless the server turns pickupAllBlocks on; beds are on the deny list by wildcard.
        tests.test("plain_and_denied_blocks_stay", ROOM, helper -> {
            ServerPlayer player = player(helper, true);
            helper.setBlock(CHEST, Blocks.STONE);
            use(helper, player, CHEST, Direction.UP);
            helper.assertBlockPresent(Blocks.STONE, CHEST);
            BlockPos bed = new BlockPos(1, 1, 2);
            helper.setBlock(bed, RED_BED);
            use(helper, player, bed, Direction.UP);
            helper.assertBlockPresent(RED_BED, bed);
            helper.assertTrue(!Carrying.get(player).isCarrying(), "neither stone nor a bed should be carried");
            done(helper, player);
        });

        // A block that wants the click for itself (Homely's tub labels say so with ALLOW) is not picked up; the same
        // block is, once the click is an ordinary one.
        tests.test("blocks_can_keep_the_click", ROOM, helper -> {
            ServerPlayer player = player(helper, true);
            fillChest(helper, CHEST);
            BlockPos chest = helper.absolutePos(CHEST);
            boolean[] keep = {true};
            events().listen(InteractEvents.UseBlock.class, e -> {
                if (keep[0] && e.player() == player && e.hit().getBlockPos().equals(chest)) e.setBlockResult(EventResult.ALLOW);
            });
            use(helper, player, CHEST, Direction.UP);
            helper.assertBlockPresent(Blocks.CHEST, CHEST);
            helper.assertTrue(!Carrying.get(player).isCarrying(), "a block that keeps the click must stay put");
            keep[0] = false;
            player.closeContainer();
            player.tickCount++;
            use(helper, player, CHEST, Direction.UP);
            helper.assertBlockPresent(Blocks.AIR, CHEST);
            done(helper, player);
        });

        tests.test("mob_is_carried_and_put_down", ROOM, helper -> {
            ServerPlayer player = player(helper, true);
            Pig pig = helper.spawn(EntityTypes.PIG, new BlockPos(2, 1, 1));
            pig.setNoAi(true);
            pig.setCustomName(Component.literal("Porky"));
            pig.setHealth(4f);

            InteractionResult picked = player.interactOn(pig, InteractionHand.MAIN_HAND, Vec3.ZERO);
            helper.assertTrue(picked.consumesAction(), "sneak + right-click on a pig should pick it up, got " + picked);
            helper.assertEntityNotPresent(EntityTypes.PIG);
            helper.assertEntityNotPresent(EntityTypes.ITEM);
            helper.assertTrue(Carrying.get(player).isCarrying(CarryData.Type.ENTITY), "the player should carry an entity");

            player.tickCount++;
            use(helper, player, TARGET_FLOOR, Direction.UP);
            List<Pig> pigs = helper.getLevel().getEntitiesOfClass(Pig.class, new AABB(helper.absolutePos(TARGET)).inflate(1));
            helper.assertTrue(pigs.size() == 1, "one pig should stand where it was put down, found " + pigs.size());
            Pig back = pigs.get(0);
            helper.assertTrue("Porky".equals(back.getName().getString()), "the pig's name should survive, is " + back.getName().getString());
            helper.assertTrue(back.getHealth() == 4f, "the pig's health should survive, is " + back.getHealth());
            helper.assertTrue(back.isNoAi(), "the pig's other data should survive");
            helper.assertTrue(!Carrying.get(player).isCarrying(), "the player should carry nothing after putting the pig down");
            back.discard();
            done(helper, player);
        });

        tests.test("hostile_mobs_are_left_alone_in_survival", ROOM, helper -> {
            ServerPlayer player = player(helper, true);
            Zombie zombie = helper.spawn(EntityTypes.ZOMBIE, new BlockPos(2, 1, 1));
            zombie.setNoAi(true);
            player.interactOn(zombie, InteractionHand.MAIN_HAND, Vec3.ZERO);
            helper.assertTrue(zombie.isAlive() && !Carrying.get(player).isCarrying(), "a survival player must not pick up a zombie by default");
            zombie.discard();
            done(helper, player);
        });

        // Dying puts the load down next to the body, contents and all.
        tests.test("death_puts_the_load_down", ROOM, helper -> {
            ServerPlayer player = player(helper, true);
            fillChest(helper, CHEST);
            use(helper, player, CHEST, Direction.UP);
            helper.assertTrue(Carrying.get(player).isCarrying(), "the player should carry the chest before dying");
            // The mock player shrugs off /kill, so it dies directly; the real-server test kills a real player.
            player.setHealth(0);
            player.die(player.damageSources().genericKill());
            BlockPos dropped = findChest(helper);
            helper.assertTrue(dropped.distManhattan(STAND) == 1, "the chest should land right next to the player, landed at " + dropped);
            ChestBlockEntity chest = helper.getBlockEntity(dropped, ChestBlockEntity.class);
            helper.assertTrue(chest.getItem(5).is(Items.DIAMOND) && chest.getItem(5).getCount() == 7, "the dropped chest should still hold its diamonds");
            helper.assertEntityNotPresent(EntityTypes.ITEM);
            helper.assertTrue(!Carrying.get(player).isCarrying(), "a dead player carries nothing");
            done(helper, player);
        });

        // What the game keeps for operators stays put for everyone else, creative mode or not.
        tests.test("operator_blocks_stay", ROOM, helper -> {
            ServerPlayer player = player(helper, true);
            player.setGameMode(GameType.CREATIVE);
            helper.assertTrue(!player.canUseGameMasterBlocks(), "the test needs a player who is not an operator");
            for (Block block : List.of(Blocks.COMMAND_BLOCK, Blocks.STRUCTURE_BLOCK, Blocks.JIGSAW)) {
                helper.setBlock(CHEST, block);
                use(helper, player, CHEST, Direction.UP);
                helper.assertBlockPresent(block, CHEST);
                helper.assertTrue(!Carrying.get(player).isCarrying(), "a creative player who is not an operator must not carry a " + block);
            }
            helper.setBlock(CHEST, Blocks.AIR);
            MinecartCommandBlock cart = helper.spawn(EntityTypes.COMMAND_BLOCK_MINECART, CHEST);
            player.interactOn(cart, InteractionHand.MAIN_HAND, Vec3.ZERO);
            helper.assertTrue(cart.isAlive() && !Carrying.get(player).isCarrying(), "nor a command block minecart");
            cart.discard();

            // An operator in creative mode still can.
            var players = helper.getLevel().getServer().getPlayerList();
            players.op(player.nameAndId(), Optional.of(LevelBasedPermissionSet.GAMEMASTER), Optional.empty());
            helper.assertTrue(player.canUseGameMasterBlocks(), "the player should be an operator now");
            helper.setBlock(CHEST, Blocks.COMMAND_BLOCK);
            use(helper, player, CHEST, Direction.UP);
            helper.assertTrue(Carrying.get(player).isCarrying(CarryData.Type.BLOCK), "an operator should be able to carry a command block");
            players.deop(player.nameAndId());
            Carrying.clear(player);
            done(helper, player);
        });

        // Dying in someone's claim puts the load down outside it, or drops it as an item when there is no such place.
        tests.test("death_respects_protection", ROOM, helper -> {
            BlockPos outside = new BlockPos(5, 1, 5);
            for (boolean allProtected : new boolean[] {false, true}) {
                ServerPlayer player = player(helper, true);
                events().listen(Protection.Query.class, q -> {
                    if (q.player() == player && q.action() == Protection.Action.PLACE && (allProtected || !q.pos().equals(helper.absolutePos(outside)))) {
                        q.setResult(EventResult.DENY);
                    }
                });
                fillChest(helper, CHEST);
                use(helper, player, CHEST, Direction.UP);
                helper.assertTrue(Carrying.get(player).isCarrying(), "the player should carry the chest before dying");
                player.setHealth(0);
                player.die(player.damageSources().genericKill());
                helper.assertTrue(!Carrying.get(player).isCarrying(), "a dead player carries nothing");
                if (allProtected) {
                    helper.assertBlockPresent(Blocks.AIR, STAND);
                    List<ItemEntity> drops = helper.getEntities(EntityTypes.ITEM);
                    helper.assertTrue(drops.size() == 1 && drops.get(0).getItem().is(Items.CHEST), "the chest should drop as one item, found " + drops);
                    var inside = drops.get(0).getItem().get(DataComponents.CONTAINER);
                    helper.assertTrue(inside != null && inside.nonEmptyItemCopyStream().anyMatch(s -> s.is(Items.DIAMOND) && s.getCount() == 7),
                            "the dropped chest should keep its contents: " + inside);
                    drops.forEach(ItemEntity::discard);
                } else {
                    BlockPos dropped = findChest(helper);
                    helper.assertTrue(dropped.equals(outside), "the chest should land where the player may build, landed at " + dropped);
                    helper.assertContainerContains(dropped, Items.DIAMOND);
                    helper.getBlockEntity(dropped, ChestBlockEntity.class).clearContent();
                    helper.setBlock(dropped, Blocks.AIR);
                }
                helper.getLevel().getServer().getPlayerList().remove(player);
            }
            helper.succeed();
        });

        // A player made to stop carrying by an admin: the load goes down where they stand.
        tests.test("place_carried_finds_room", ROOM, helper -> {
            ServerPlayer player = player(helper, true);
            fillChest(helper, CHEST);
            use(helper, player, CHEST, Direction.UP);
            Placement.placeCarried(player);
            BlockPos dropped = findChest(helper);
            helper.assertTrue(dropped.distManhattan(STAND) == 1, "the chest should land right next to the player, landed at " + dropped);
            helper.assertContainerContains(dropped, Items.DIAMOND);
            helper.assertTrue(!Carrying.get(player).isCarrying(), "the player should carry nothing afterwards");
            done(helper, player);
        });

        // What clients are sent leaves the chest's contents out.
        tests.test("clients_do_not_get_contents", ROOM, helper -> {
            ServerPlayer player = player(helper, true);
            fillChest(helper, CHEST);
            use(helper, player, CHEST, Direction.UP);
            CarryData carry = Carrying.get(player);
            io.netty.buffer.ByteBuf buf = io.netty.buffer.Unpooled.buffer();
            CarryData.STREAM_CODEC.encode(buf, carry);
            CarryData sent = CarryData.STREAM_CODEC.decode(buf);
            helper.assertTrue(sent.isCarrying(CarryData.Type.BLOCK) && sent.blockState().is(Blocks.CHEST), "clients should learn it is a chest");
            helper.assertTrue(!sent.hasBlockEntity() && !sent.toString().contains("diamond"), "clients must not be sent the contents: " + sent);
            helper.assertTrue(sent.slot() == carry.slot() && sent.slowLevel() == carry.slowLevel(), "slot and weight should arrive");
            Carrying.clear(player);
            done(helper, player);
        });

        // What is saved with the player reads back the same, and still holds the contents.
        tests.test("saved_load_reads_back", ROOM, helper -> {
            ServerPlayer player = player(helper, true);
            fillChest(helper, CHEST);
            use(helper, player, CHEST, Direction.UP);
            CarryData carry = Carrying.get(player);
            var ops = helper.getLevel().registryAccess().createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE);
            net.minecraft.nbt.Tag saved = CarryData.CODEC.encodeStart(ops, carry).getOrThrow();
            CarryData loaded = CarryData.CODEC.parse(ops, saved).getOrThrow();
            helper.assertTrue(loaded.equals(carry) && loaded.hasBlockEntity(), "the saved load should read back the same: " + loaded);
            Carrying.set(player, loaded);
            player.tickCount++;
            use(helper, player, TARGET_FLOOR, Direction.UP);
            ChestBlockEntity chest = helper.getBlockEntity(TARGET, ChestBlockEntity.class);
            helper.assertTrue(chest.getItem(5).is(Items.DIAMOND) && chest.getItem(5).getCount() == 7, "a load read back from a save should keep its contents");
            done(helper, player);
        });

        // List entries: ids, wildcards and tags.
        tests.test("list_matching", o -> o.emptyStructure(1, 1, 1).maxTicks(20), helper -> {
            helper.assertTrue(CarryLists.matchesWildcards("minecraft:red_bed", "minecraft:*_bed"), "*_bed should match red_bed");
            helper.assertTrue(!CarryLists.matchesWildcards("minecraft:bedrock", "minecraft:*_bed"), "*_bed should not match bedrock");
            helper.assertTrue(CarryLists.matchesWildcards("create:gearbox", "create:*"), "create:* should match everything from create");
            helper.assertTrue(!CarryLists.matchesWildcards("minecraft:chest", "create:*"), "create:* should not match minecraft");
            helper.assertTrue(CarryLists.matchesAny("minecraft:chest", List.of("minecraft:barrel", "minecraft:chest"), tag -> false), "an exact id should match");
            helper.assertTrue(CarryLists.matchesAny("minecraft:chest", List.of("#c:chests"), tag -> tag.equals(Identifier.parse("c:chests"))), "a tag entry should ask the tag");
            helper.assertTrue(!CarryLists.matchesAny("minecraft:chest", List.of("#c:chests", "minecraft:*_bed"), tag -> false), "nothing should match");
            helper.assertTrue(!CarryLists.isPermitted(RED_BED.defaultBlockState()), "beds are denied by default");
            helper.assertTrue(CarryLists.isPermitted(Blocks.CHEST.defaultBlockState()), "chests are allowed by default");
            helper.assertTrue(CarryLists.isPropertyException(ChestBlock.TYPE), "a chest's single/double type is worked out again on placing");
            helper.assertTrue("carry.block.minecraft.chest".equals(Pickup.permissionFor("block", Identifier.parse("minecraft:chest"))), "permission ids");
            helper.assertTrue("carry.entity.some_mod.big_pig".equals(Pickup.permissionFor("entity", Identifier.parse("some_mod:big/pig"))), "permission ids keep to a-z 0-9 _ -");
            helper.succeed();
        });
    }

    /** The shared event bus. Game tests get no mod context, so it is fetched from the running loader. */
    private static EventBus events() {
        try {
            Class<?> runtime = Class.forName("net.voxelyn.loader.runtime.ModRuntime");
            return (EventBus) runtime.getMethod("events").invoke(runtime.getMethod("get").invoke(null));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("the loader's event bus moved", e);
        }
    }

    private static ServerPlayer player(GameTestHelper helper, boolean sneaking) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        Vec3 at = helper.absoluteVec(Vec3.atBottomCenterOf(STAND));
        player.setPos(at.x, at.y, at.z);
        player.setShiftKeyDown(sneaking);
        return player;
    }

    private static void fillChest(GameTestHelper helper, BlockPos pos) {
        helper.setBlock(pos, Blocks.CHEST);
        ChestBlockEntity chest = helper.getBlockEntity(pos, ChestBlockEntity.class);
        // The name first: applying components also resets the contents.
        chest.applyComponents(DataComponentMap.builder().set(DataComponents.CUSTOM_NAME, Component.literal("Treasure")).build(), DataComponentPatch.EMPTY);
        chest.setItem(5, new ItemStack(Items.DIAMOND, 7));
        chest.setItem(26, new ItemStack(Items.OAK_LOG, 64));
    }

    /** The one chest in the test room. */
    private static BlockPos findChest(GameTestHelper helper) {
        BlockPos found = null;
        for (BlockPos pos : BlockPos.betweenClosed(0, 0, 0, 6, 3, 6)) {
            if (helper.getBlockState(pos).is(Blocks.CHEST)) {
                helper.assertTrue(found == null, "only one chest should exist, found " + found + " and " + pos);
                found = pos.immutable();
            }
        }
        helper.assertTrue(found != null, "the chest should be somewhere in the room");
        return found;
    }

    private static InteractionResult use(GameTestHelper helper, ServerPlayer player, BlockPos pos, Direction face) {
        BlockPos abs = helper.absolutePos(pos);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(abs), face, abs, false);
        return player.gameMode.useItemOn(player, helper.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
    }

    private static void done(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }
}
