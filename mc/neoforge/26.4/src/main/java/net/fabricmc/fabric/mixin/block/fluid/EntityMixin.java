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

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.common.extensions.IEntityExtension;

import net.fabricmc.fabric.api.block.v1.fluid.EntityFluidExtension;

import io.github.cmdralph.fabricated.neoforge.fluid.FabricFluids;

@Mixin(Entity.class)
abstract class EntityMixin implements EntityFluidExtension, IEntityExtension {
	@Inject(method = "onEnterFluid", at = @At("TAIL"))
	private void onEnterFluidCustom(Holder<Fluid> fluid, CallbackInfo ci) {
		fluid.value().onEntityFluidEnter((Entity) (Object) this);
	}

	@Override
	public boolean isInFluid(TagKey<Fluid> fluid) {
		return ((Entity) (Object) this).getFluidInteraction().isInFluid(fluid);
	}

	@Override
	public boolean isInFluid(ResourceKey<Fluid> fluid) {
		return ((Entity) (Object) this).getFluidInteraction().isInFluid(fluid);
	}

	@Override
	public boolean isEyeInFluid(ResourceKey<Fluid> fluid) {
		return ((Entity) (Object) this).getFluidInteraction().isEyeInFluid(fluid);
	}

	@Override
	public double getFluidHeight(ResourceKey<Fluid> fluid) {
		// NeoForge tracks one height per fluid, so asking it for the registered fluid gives what upstream's maximum does.
		Fluid type = BuiltInRegistries.FLUID.getValue(fluid);
		return type == null ? 0.0 : ((Entity) (Object) this).getFluidInteraction().getFluidHeight(type);
	}

	/**
	 * Where NeoForge's air code asks a vehicle whether it throws its rider off with the rider's eyes in the fluid.
	 * NeoForge answers for the fluids in its tag {@code neoforge:dismounts_entities}, which holds water alone. Vanilla
	 * does so for any fluid tagged {@code minecraft:water}, and upstream also for one that drowns the rider (it widens
	 * the eye test of the branch that holds the dismount), so a Fabric mod's fluid answers as upstream does.
	 */
	@Override
	public boolean dismountsUnderFluid(Holder<Fluid> fluid, Entity rider) {
		if (!FabricFluids.isFabric(fluid.value())) return IEntityExtension.super.dismountsUnderFluid(fluid, rider);
		return ((Entity) (Object) this).dismountsUnderwater()
				&& (fluid.is(FluidTags.WATER) || rider instanceof LivingEntity living && living.canDrownInFluid(fluid));
	}
}
