package net.fabricmc.fabric.mixin.transfer;

import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Util;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.common.SoundAction;
import net.neoforged.neoforge.common.SoundActions;
import net.neoforged.neoforge.common.extensions.IFluidExtension;
import net.neoforged.neoforge.fluids.FluidStack;

import io.github.cmdralph.fabricated.neoforge.fluid.FabricFluids;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariantAttributes;

/**
 * Answers what NeoForge asks a fluid about itself (its name, its light and the sound of a bucket emptying) from
 * {@link FluidVariantAttributes} for the fluids of Fabric mods, which have no NeoForge properties to say it with. The
 * sound of a bucket filling is the fluid's pickup sound, which {@link FluidMixin} answers. NeoForge 26.4 has no hook for
 * a fluid's temperature or viscosity, so those attributes are not passed on. Every other fluid keeps NeoForge's answers.
 */
@Mixin(Fluid.class)
abstract class FluidAttributesMixin implements IFluidExtension {
	@Override
	public Component getDescription() {
		if (!FabricFluids.isFabric((Fluid) (Object) this)) return IFluidExtension.super.getDescription();
		return FluidVariantAttributes.getName(FluidVariant.of((Fluid) (Object) this));
	}

	@Override
	public Component getDescription(FluidStack stack) {
		if (!FabricFluids.isFabric((Fluid) (Object) this)) return IFluidExtension.super.getDescription(stack);
		return this.getDescription();
	}

	/** The key of the name Fabric's default attributes give the fluid: its block's, or one made from its id without one. */
	@Override
	public String getDescriptionId() {
		Fluid fluid = (Fluid) (Object) this;
		if (!FabricFluids.isFabric(fluid)) return IFluidExtension.super.getDescriptionId();
		Block block = fluid.defaultFluidState().createLegacyBlock().getBlock();
		return block == Blocks.AIR ? Util.makeDescriptionId("block", BuiltInRegistries.FLUID.getKey(fluid)) : block.getDescriptionId();
	}

	@Override
	public String getDescriptionId(FluidStack stack) {
		if (!FabricFluids.isFabric((Fluid) (Object) this)) return IFluidExtension.super.getDescriptionId(stack);
		return this.getDescriptionId();
	}

	@Override
	public int getLightEmission() {
		if (!FabricFluids.isFabric((Fluid) (Object) this)) return IFluidExtension.super.getLightEmission();
		return FluidVariantAttributes.getLuminance(FluidVariant.of((Fluid) (Object) this));
	}

	@Override
	public @Nullable SoundEvent getSound(SoundAction action) {
		Fluid fluid = (Fluid) (Object) this;
		if (action == SoundActions.BUCKET_EMPTY && FabricFluids.isFabric(fluid)) {
			return FluidVariantAttributes.getEmptySound(FluidVariant.of(fluid));
		}

		return IFluidExtension.super.getSound(action);
	}
}
