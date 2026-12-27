/*
 * Voxelyn Carry, a modified version of Carry On (https://github.com/Tschipp/CarryOn).
 *
 * GNU Lesser General Public License v3
 * Copyright (C) 2024 Tschipp (Carry On, tschipp.carryon.common.carry.CarryOnData)
 * Modified in 2026 for Voxelyn Carry: an immutable value stored as a Voxelyn attachment; no scripts, key state or carried players; clients are not sent block entity contents.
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

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntitySpawnRequest;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.level.storage.ValueInput;

/**
 * What a player is carrying: nothing, a block (its state and its block entity's saved data) or an entity (its saved
 * data). Immutable: every change makes a new value, which is what the attachment system saves and syncs.
 */
public final class CarryData {
    /** What kind of thing is carried. */
    public enum Type { NONE, BLOCK, ENTITY }

    /** Carrying nothing. */
    public static final CarryData EMPTY = new CarryData(new CompoundTag());

    /** Saved with the player. */
    public static final Codec<CarryData> CODEC = CompoundTag.CODEC.xmap(CarryData::new, d -> d.tag.copy());

    /**
     * Sent to the carrier and everyone who can see them. The block entity's saved data stays on the server: clients
     * draw the block from its state, and a chest's contents are nobody else's business.
     */
    public static final StreamCodec<ByteBuf, CarryData> STREAM_CODEC =
            ByteBufCodecs.TRUSTED_COMPOUND_TAG.map(CarryData::new, CarryData::clientTag);

    private static final String TYPE = "type";
    private static final String BLOCK = "block";
    private static final String BLOCK_ENTITY = "tile";
    private static final String ENTITY = "entity";
    private static final String SLOT = "selected";
    private static final String SLOW = "slow";

    private final CompoundTag tag;
    private final Type type;

    private CarryData(CompoundTag tag) {
        this.tag = tag;
        Type t = Type.NONE;
        String name = tag.getStringOr(TYPE, "NONE");
        for (Type candidate : Type.values()) {
            if (candidate.name().equals(name)) {
                t = candidate;
            }
        }
        this.type = t;
    }

    /**
     * A carried block.
     *
     * @param state       the block's state
     * @param blockEntity its block entity, or null if it has none
     * @param registries  for saving the block entity
     * @param slot        the hotbar slot the player had selected, kept selected while carrying
     * @param reporter    where save problems go
     */
    public static CarryData ofBlock(BlockState state, BlockEntity blockEntity, HolderLookup.Provider registries, int slot,
                                    ProblemReporter reporter) {
        CompoundTag tag = new CompoundTag();
        tag.putString(TYPE, Type.BLOCK.name());
        if (state.hasProperty(BlockStateProperties.WATERLOGGED)) {
            state = state.setValue(BlockStateProperties.WATERLOGGED, false);
        }
        tag.put(BLOCK, NbtUtils.writeBlockState(state));
        if (blockEntity != null) {
            TagValueOutput output = TagValueOutput.createWithContext(reporter, registries);
            blockEntity.saveWithId(output);
            tag.put(BLOCK_ENTITY, output.buildResult());
        }
        tag.putInt(SLOT, slot);
        return new CarryData(tag);
    }

    /**
     * A carried entity.
     *
     * @param entity   the entity, still in the world
     * @param slot     the hotbar slot the player had selected
     * @param reporter where save problems go
     */
    public static CarryData ofEntity(Entity entity, int slot, ProblemReporter reporter) {
        CompoundTag tag = new CompoundTag();
        tag.putString(TYPE, Type.ENTITY.name());
        TagValueOutput output = TagValueOutput.createWithContext(reporter, entity.registryAccess());
        entity.save(output);
        tag.put(ENTITY, output.buildResult());
        tag.putInt(SLOT, slot);
        return new CarryData(tag);
    }

    /** The same load with a different slowness level (0 is the lightest). */
    public CarryData withSlowLevel(int level) {
        CompoundTag copy = tag.copy();
        copy.putInt(SLOW, level);
        return new CarryData(copy);
    }

    public Type type() {
        return type;
    }

    public boolean isCarrying() {
        return type != Type.NONE;
    }

    public boolean isCarrying(Type type) {
        return this.type == type;
    }

    /** The hotbar slot that stays selected while carrying. */
    public int slot() {
        return tag.getIntOr(SLOT, 0);
    }

    /** How much the load slows the carrier: 0 (15% slower) to 4 (75% slower). */
    public int slowLevel() {
        return tag.getIntOr(SLOW, 0);
    }

    /** How much saved data the load has, in characters; fuller containers weigh more. */
    public int dataSize() {
        return tag.toString().length();
    }

    /** The carried block's state. */
    public BlockState blockState() {
        requireType(Type.BLOCK);
        return NbtUtils.readBlockState(BuiltInRegistries.BLOCK, tag.getCompoundOrEmpty(BLOCK));
    }

    /** Whether the carried block has block entity data (only known on the server). */
    public boolean hasBlockEntity() {
        return tag.contains(BLOCK_ENTITY);
    }

    /**
     * The carried block's block entity, loaded for a position.
     *
     * @return a new block entity, or null if the block has none
     */
    public BlockEntity createBlockEntity(BlockPos pos, BlockState state, HolderLookup.Provider registries) {
        requireType(Type.BLOCK);
        if (!tag.contains(BLOCK_ENTITY)) {
            return null;
        }
        return BlockEntity.loadStatic(pos, state, tag.getCompoundOrEmpty(BLOCK_ENTITY), registries);
    }

    /** The carried entity's saved data. */
    public CompoundTag entityTag() {
        requireType(Type.ENTITY);
        return tag.getCompoundOrEmpty(ENTITY);
    }

    /**
     * The carried entity, made new from its saved data; not yet in the world.
     *
     * @return the entity, or empty if its type no longer exists or its data can't be read
     */
    public Optional<Entity> createEntity(Level level, ProblemReporter reporter) {
        requireType(Type.ENTITY);
        ValueInput in = TagValueInput.create(reporter, level.registryAccess(), tag.getCompoundOrEmpty(ENTITY));
        return EntityType.create(in, level, new EntitySpawnRequest(EntitySpawnReason.BUCKET, false));
    }

    private CompoundTag clientTag() {
        if (!tag.contains(BLOCK_ENTITY)) {
            return tag;
        }
        CompoundTag copy = tag.copy();
        copy.remove(BLOCK_ENTITY);
        return copy;
    }

    private void requireType(Type wanted) {
        if (type != wanted) {
            throw new IllegalStateException("carrying " + type + ", not " + wanted);
        }
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof CarryData other && tag.equals(other.tag);
    }

    @Override
    public int hashCode() {
        return tag.hashCode();
    }

    @Override
    public String toString() {
        return "CarryData" + tag;
    }
}
