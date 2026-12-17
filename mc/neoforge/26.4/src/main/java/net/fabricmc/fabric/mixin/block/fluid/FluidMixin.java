/*
 * Copyright (c) 2016, 2017, 2018, 2019 FabricMC
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package net.fabricmc.fabric.mixin.block.fluid;

import java.util.OptionalDouble;

import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidIds;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.material.WaterFluid;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.extensions.IFluidExtension;

import io.github.cmdralph.fabricated.neoforge.fluid.FabricFluids;
import net.fabricmc.fabric.api.block.v1.fluid.FabricFluid;
import net.fabricmc.fabric.impl.block.fluid.FabricFluidPropertiesData;

/**
 * Implements {@link FabricFluid} on every fluid, as upstream does, and answers NeoForge's hooks for the fluids of Fabric
 * mods from it. Upstream mixes into the entity code that asks which fluid moves an entity, drowns it, floats a boat or
 * pushes an item; NeoForge replaced that code with questions to the fluid, so the answers go where it asks. Every hook
 * keeps NeoForge's answer for a fluid that no Fabric mod registered (see {@link FabricFluids}).
 */
@Mixin(Fluid.class)
abstract class FluidMixin implements FabricFluid, IFluidExtension {
	@Unique
	private static final OptionalDouble WATER_ITEM_MOVEMENT_MULTIPLIER = OptionalDouble.of(0.99);
	@Unique
	private static final OptionalDouble LAVA_ITEM_MOVEMENT_MULTIPLIER = OptionalDouble.of(0.95);

	@Shadow
	@Final
	private Holder.Reference<Fluid> builtInRegistryHolder;

	@Unique
	private boolean canEntityMoveDown;
	@Unique
	private boolean canEntityDrownIn;
	@Unique
	private boolean supportBoats;
	@Unique
	private boolean canEntitySprintIn;
	@Unique
	private OptionalDouble itemEntityMovementMultiplier;

	@Inject(method = "<init>", at = @At("TAIL"))
	private void copyProperties(Fluid.Properties properties, CallbackInfo ci) {
		FabricFluidPropertiesData fabricProperties = ((FabricFluidPropertiesData.Getter) properties).fabric$properties();

		this.canEntityDrownIn = fabricProperties.canEntityDrownIn;
		this.canEntityMoveDown = fabricProperties.canEntityMoveDown;
		this.supportBoats = fabricProperties.supportBoats;
		this.canEntitySprintIn = fabricProperties.canEntitySprintIn;
		this.itemEntityMovementMultiplier = fabricProperties.itemEntityMovementMultiplier;
	}

	@Override
	public boolean handleEntityTravelInFluid(LivingEntity entity, Vec3 input, double baseGravity, boolean isFalling, double oldY) {
		if ((Object) this == Fluids.WATER) {
			((LivingEntityAccessor) entity).callTravelInWater(input, baseGravity, isFalling, oldY);
		} else if ((Object) this == Fluids.LAVA) {
			((LivingEntityAccessor) entity).callTravelInLava(input, baseGravity, isFalling, oldY);
		} else if ((Object) this instanceof WaterFluid) {
			FabricFluid.travelLikeInWater(entity, (Fluid) (Object) this, input, baseGravity, isFalling, oldY);
		} else {
			FabricFluid.travelLikeInLava(entity, (Fluid) (Object) this, input, baseGravity, isFalling, oldY);
		}

		return true;
	}

	@Override
	public OptionalDouble getItemEntityMovementMultiplier(ItemEntity item) {
		if ((Object) this == Fluids.WATER) {
			return WATER_ITEM_MOVEMENT_MULTIPLIER;
		} else if ((Object) this == Fluids.LAVA) {
			return LAVA_ITEM_MOVEMENT_MULTIPLIER;
		}

		return this.itemEntityMovementMultiplier;
	}

	@Override
	public boolean canEntityMoveDown(Entity entity) {
		return this.builtInRegistryHolder.is(FluidTags.WATER) || this.canEntityMoveDown;
	}

	@Override
	public boolean canEntityDrownInFluid(LivingEntity entity) {
		return this.builtInRegistryHolder.is(FluidTags.WATER) || this.canEntityDrownIn;
	}

	@Override
	public boolean canSupportBoats(Entity entity) {
		return this.builtInRegistryHolder.is(FluidTags.WATER) || this.supportBoats;
	}

	@Override
	public boolean canEntitySprintInFluid(LivingEntity entity) {
		return (this.builtInRegistryHolder.is(FluidIds.WATER) || this.canEntitySprintIn) && entity.isEyeInFluid(this.builtInRegistryHolder.key());
	}

	@Unique
	private boolean fabric$isFabricFluid() {
		return FabricFluids.isFabric((Fluid) (Object) this);
	}

	/**
	 * Where NeoForge's {@code LivingEntity.travelInFluid} asks each fluid the entity is in whether it moves the entity.
	 * Upstream asks only when the entity isn't in water (vanilla's water movement comes first), and the entity may
	 * override how it moves in the fluid.
	 */
	@Override
	public boolean move(LivingEntity entity, Vec3 movementVector, double gravity) {
		if (!this.fabric$isFabricFluid()) return IFluidExtension.super.move(entity, movementVector, gravity);
		if (entity.isInWater()) return false;
		// The state travelInFluid read before asking any fluid: nothing moves the entity until one answers true.
		return entity.travelInFluid(this.builtInRegistryHolder, movementVector, gravity, entity.getDeltaMovement().y <= 0.0, entity.getY());
	}

	/**
	 * Where NeoForge's {@code ItemEntity} asks the fluid it floats highest in how it moves the item. A fluid without a
	 * multiplier lets the item fall as through air.
	 */
	@Override
	public void setItemMovement(ItemEntity entity) {
		if (!this.fabric$isFabricFluid()) {
			IFluidExtension.super.setItemMovement(entity);
			return;
		}

		OptionalDouble multiplier = this.getItemEntityMovementMultiplier(entity);

		if (multiplier.isPresent()) {
			entity.setFluidMovement(multiplier.getAsDouble());
		} else if (entity.getGravity() != 0.0) {
			entity.addDeltaMovement(0.0, -entity.getGravity(), 0.0);
		}
	}

	/**
	 * Where NeoForge's air supply code asks whether an entity with its eyes in the fluid can't breathe. Vanilla's
	 * drowning, which upstream extends to the fluid, is for entities that can't breathe under water.
	 */
	@Override
	@SuppressWarnings("deprecation")
	public boolean canDrownIn(LivingEntity entity) {
		if (!this.fabric$isFabricFluid()) return IFluidExtension.super.canDrownIn(entity);
		return !entity.canBreatheUnderwater() && entity.canDrownInFluid(this.builtInRegistryHolder);
	}

	@Override
	public boolean supportsBoating(AbstractBoat boat) {
		if (!this.fabric$isFabricFluid()) return IFluidExtension.super.supportsBoating(boat);
		return this.canSupportBoats(boat);
	}

	// A Fabric fluid has no NeoForge properties to set: it is water-like to what it affects when the water tag says so
	// (as in vanilla), and pathfinding goes by the tags too (null is vanilla's answer).

	@Override
	public boolean canExtinguish(Entity entity) {
		if (!this.fabric$isFabricFluid()) return IFluidExtension.super.canExtinguish(entity);
		return this.builtInRegistryHolder.is(FluidTags.WATER);
	}

	@Override
	public boolean canExtinguish(FluidState state, BlockGetter getter, BlockPos pos) {
		if (!this.fabric$isFabricFluid()) return IFluidExtension.super.canExtinguish(state, getter, pos);
		return this.builtInRegistryHolder.is(FluidTags.WATER);
	}

	@Override
	public boolean canHydrate(Entity entity) {
		if (!this.fabric$isFabricFluid()) return IFluidExtension.super.canHydrate(entity);
		return this.builtInRegistryHolder.is(FluidTags.WATER);
	}

	@Override
	public boolean canHydrate(FluidState state, BlockGetter getter, BlockState source, BlockPos sourcePos) {
		if (!this.fabric$isFabricFluid()) return IFluidExtension.super.canHydrate(state, getter, source, sourcePos);
		return this.builtInRegistryHolder.is(FluidTags.WATER);
	}

	@Override
	public @Nullable PathType getBlockPathType(FluidState state, BlockGetter level, BlockPos pos, @Nullable Mob mob, boolean canFluidLog) {
		if (!this.fabric$isFabricFluid()) return IFluidExtension.super.getBlockPathType(state, level, pos, mob, canFluidLog);
		return null;
	}

	@Override
	public @Nullable PathType getAdjacentBlockPathType(FluidState state, BlockGetter level, BlockPos pos, @Nullable Mob mob, PathType originalType) {
		if (!this.fabric$isFabricFluid()) return IFluidExtension.super.getAdjacentBlockPathType(state, level, pos, mob, originalType);
		return null;
	}
}
