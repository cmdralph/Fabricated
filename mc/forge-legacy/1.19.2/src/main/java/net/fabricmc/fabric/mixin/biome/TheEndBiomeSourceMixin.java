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
package net.fabricmc.fabric.mixin.biome;

import java.util.Set;
import java.util.function.Supplier;

import com.google.common.base.Suppliers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.TheEndBiomeSource;

import net.fabricmc.fabric.impl.biome.TheEndBiomeData;

@Mixin(TheEndBiomeSource.class)
public class TheEndBiomeSourceMixin extends BiomeSourceMixin {
	@Unique
	private Supplier<TheEndBiomeData.Overrides> overrides;

	@Unique
	private boolean biomeSetModified = false;

	@Unique
	private boolean hasCheckedForModifiedSet = false;

	@Inject(method = "<init>(Lnet/minecraft/core/Registry;)V", at = @At("RETURN"))
	private void init(Registry<Biome> biomeRegistry, CallbackInfo ci) {
		overrides = Suppliers.memoize(() -> TheEndBiomeData.createOverrides(biomeRegistry));
	}

	@Inject(method = "getNoiseBiome", at = @At("RETURN"), cancellable = true)
	private void getWeightedEndBiome(int biomeX, int biomeY, int biomeZ, Climate.Sampler noise, CallbackInfoReturnable<Holder<Biome>> cir) {
		cir.setReturnValue(overrides.get().pick(biomeX, biomeY, biomeZ, noise, cir.getReturnValue()));
	}

	/**
	 * Fabricated: Forge 43 keeps a biome source's biomes behind a lazy supplier, whose set a Fabric mod's read of vanilla's
	 * field gets too ({@code BiomeSourcePossibleBiomesBridgeMixin}), where upstream adds the custom End biomes to vanilla's
	 * set at each read: they go into the set the supplier gives, itself, at each read where it lacks them, so a set
	 * written before the game first reads it, a read of vanilla's field, the game's own and an in-place change of it see
	 * the one set, as on Fabric. A set holding them already is left as it is: fastutil's {@code addAll}, on Forge's own
	 * set, makes room for every biome it is handed before it finds them there, so it grew the set's table at a later read.
	 */
	@Override
	protected Set<Holder<Biome>> fabric_modifyBiomeSet(Set<Holder<Biome>> biomes) {
		if (!hasCheckedForModifiedSet) {
			hasCheckedForModifiedSet = true;
			biomeSetModified = !overrides.get().customBiomes.isEmpty();
		}
		if (biomeSetModified) {
			for (Holder<Biome> biome : overrides.get().customBiomes) {
				if (!biomes.contains(biome)) biomes.add(biome);
			}
		}
		return biomes;
	}
}
