package io.github.cmdralph.fabricated.neoforge.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;

import io.github.cmdralph.fabricated.neoforge.fluid.FabricFluidType;
import it.unimi.dsi.fastutil.objects.Object2DoubleMap;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.fluids.FluidType;

/**
 * An entity's checks of the water tag count a Fabric fluid that is water to it, as vanilla's do (FLUID-7). NeoForge 21.1
 * and 21.11 answer them for their own water type alone, where vanilla goes by the fluids' tags, so in a Fabric fluid tagged
 * {@code minecraft:water} the game's {@code isInWater} (on 21.1; 21.11 goes by the water-like types there) and {@code
 * isUnderWater} said no: a fish lost its air. The checks are answered together, as the game reads them together: in water
 * but not under it, 21.1 takes a player for wading and stops the sprint that starts swimming. Another mod's own fluid
 * type keeps NeoForge's answers.
 */
@Mixin(Entity.class)
abstract class EntityFabricWaterMixin {
	/** The fluid types the entity is in, with how high each reaches on it. */
	@Shadow
	protected Object2DoubleMap<FluidType> forgeFluidTypeHeight;

	@Shadow
	public abstract double getFluidHeight(TagKey<Fluid> tag);

	/** What {@code isInWater} goes by on 21.1. The entity has been pushed by then, by every fluid type it is in. */
	@ModifyReturnValue(method = "updateFluidHeightAndDoFluidPushing(Lnet/minecraft/tags/TagKey;D)Z", at = @At("RETURN"))
	private boolean fabricated$inFabricWater(boolean inFluid, TagKey<Fluid> tag) {
		return inFluid || tag == FluidTags.WATER && getFluidHeight(tag) > 0.0;
	}

	/** What {@code isUnderWater} goes by. */
	@ModifyReturnValue(method = "isEyeInFluid", at = @At("RETURN"))
	private boolean fabricated$eyesInFabricWater(boolean inFluid, TagKey<Fluid> tag) {
		return inFluid || tag == FluidTags.WATER && FabricFluidType.isWater(((Entity) (Object) this).getEyeInFluidType());
	}

	@ModifyReturnValue(method = "getFluidHeight", at = @At("RETURN"))
	private double fabricated$fabricWaterHeight(double height, TagKey<Fluid> tag) {
		if (tag != FluidTags.WATER || forgeFluidTypeHeight.isEmpty()) return height;
		for (Object2DoubleMap.Entry<FluidType> in : forgeFluidTypeHeight.object2DoubleEntrySet()) {
			if (FabricFluidType.isWater(in.getKey())) height = Math.max(height, in.getDoubleValue());
		}
		return height;
	}
}
