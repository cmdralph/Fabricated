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

package net.fabricmc.fabric.mixin.block.client.fluid;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import net.minecraft.client.player.LocalPlayer;

import io.github.cmdralph.fabricated.neoforge.fluid.FabricFluids;

/**
 * What the local player does in the fluids of Fabric mods that NeoForge decides by tags: sneaking down in a fluid, and
 * sprinting in one.
 */
@Mixin(LocalPlayer.class)
class LocalPlayerMixin {
	// NeoForge lets the player sink in any swimmable fluid where vanilla (and upstream) look at water only.
	@ModifyExpressionValue(method = "aiStep", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;isInSwimmableLiquid()Z"))
	private boolean handleCustomDownSwimmableFluids(boolean original) {
		if (original) {
			return true;
		}

		LocalPlayer player = (LocalPlayer) (Object) this;
		return player.isInFluidMatching(player, (entity, fluid, height) -> FabricFluids.isFabric(fluid.value()) && fluid.value().canEntityMoveDown(entity));
	}

	// NeoForge takes the shallow part of any swimmable fluid for shallow water.
	@ModifyExpressionValue(method = "isSprintingPossible", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;isInShallowLiquid()Z"))
	private boolean preventSprintingInFluid(boolean original) {
		if (original) {
			return true;
		}

		LocalPlayer player = (LocalPlayer) (Object) this;
		return player.isInFluidMatching(player, (entity, fluid, height) -> FabricFluids.isFabric(fluid.value()) && !entity.canSprintInFluid(fluid));
	}
}
