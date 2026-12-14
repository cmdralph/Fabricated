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

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import net.minecraft.world.entity.LivingEntity;

import net.fabricmc.fabric.api.block.v1.fluid.LivingEntityFluidExtension;

import io.github.cmdralph.fabricated.neoforge.fluid.FabricFluids;

@Mixin(LivingEntity.class)
abstract class LivingEntityMixin implements LivingEntityFluidExtension {
	/**
	 * Vanilla moves an entity in a fluid other than water as in lava, which is what an entity gets in a Fabric fluid that
	 * leaves its movement alone ({@code handleEntityTravelInFluid} answering false). NeoForge asks this once no fluid
	 * moved the entity, and gives every fluid but lava water's movement.
	 */
	@ModifyExpressionValue(method = "travelInFluid(Lnet/minecraft/world/phys/Vec3;)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;isInLava()Z"))
	private boolean moveInCustomFluidAsInLava(boolean original) {
		if (original) return true;

		LivingEntity entity = (LivingEntity) (Object) this;
		return !entity.isInWater() && entity.isInFluidMatching(entity, (self, fluid, height) -> FabricFluids.isFabric(fluid.value()));
	}
}
