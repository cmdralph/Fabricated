package io.github.cmdralph.fabricated.neoforge.fluid;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidInteractionRegistry;

/**
 * The fluid calls the shared 26.x code makes, as 26.4 has them: one fluid for a source and its flowing states, a bucket
 * named by its key, and interactions added per fluid.
 */
public final class FluidCompat {
	private FluidCompat() {
	}

	/** The still fluid of a flowing fluid (the fluid itself: a fluid is one for all its states). */
	public static Fluid stillFluid(FlowingFluid flowing) {
		return flowing.getSource().getType();
	}

	/** The bucket that holds the fluid, or air without one. */
	public static Item bucketItem(Fluid fluid) {
		return BuiltInRegistries.ITEM.getValueOrThrow(fluid.getBucket());
	}

	/** Adds an interaction to each registered fluid. */
	public static void addInteractionToEveryFluid(FluidInteractionRegistry.InteractionInformation interaction) {
		for (Fluid fluid : BuiltInRegistries.FLUID) {
			if (fluid != Fluids.EMPTY) FluidInteractionRegistry.addInteraction(fluid, interaction);
		}
	}
}
