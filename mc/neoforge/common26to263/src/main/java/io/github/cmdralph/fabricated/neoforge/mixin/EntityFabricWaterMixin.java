package io.github.cmdralph.fabricated.neoforge.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;

import io.github.cmdralph.fabricated.neoforge.fluid.FabricFluidType;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.fluids.FluidType;

/**
 * An entity's lookups of the water tag count a Fabric fluid that is water to it, as vanilla's do (FLUID-7). NeoForge
 * 26.1.2 and 26.2 answer them with a lookup of their own water type alone, though {@code isInWater} and {@code
 * isUnderWater} go by every water-like type there: in a Fabric fluid tagged {@code minecraft:water} a fish under water had
 * its eyes in none. {@code require = 0}: NeoForge 26.3 looks up by the tag itself again, so there is nothing to hook.
 */
@Mixin(Entity.class)
abstract class EntityFabricWaterMixin {
	@WrapOperation(method = "isEyeInFluid(Lnet/minecraft/tags/TagKey;)Z",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;isEyeInFluid(Lnet/neoforged/neoforge/fluids/FluidType;)Z"),
			require = 0)
	private boolean fabricated$eyesInFabricWater(Entity self, FluidType type, Operation<Boolean> original, @Local(argsOnly = true) TagKey<Fluid> tag) {
		return original.call(self, type)
				|| tag == FluidTags.WATER && self.getFluidInteraction().isEyeInFluidMatching(self, (entity, in, height) -> FabricFluidType.isWater(in));
	}

	@WrapOperation(method = "getFluidHeight(Lnet/minecraft/tags/TagKey;)D",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getFluidHeight(Lnet/neoforged/neoforge/fluids/FluidType;)D"),
			require = 0)
	private double fabricated$fabricWaterHeight(Entity self, FluidType type, Operation<Double> original, @Local(argsOnly = true) TagKey<Fluid> tag) {
		double height = original.call(self, type);
		if (tag != FluidTags.WATER) return height;
		return Math.max(height, self.getFluidInteraction().getMaxFluidHeightMatching(self, (entity, in, depth) -> FabricFluidType.isWater(in)));
	}
}
