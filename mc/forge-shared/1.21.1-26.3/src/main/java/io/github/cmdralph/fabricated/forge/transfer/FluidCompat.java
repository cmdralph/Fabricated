package io.github.cmdralph.fabricated.forge.transfer;

import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;

/**
 * What differs in a fluid's identity between Minecraft versions, for {@link FluidUnits}: up to 26.3 a flowing fluid and
 * its source are two fluids, so a fluid stack's flowing fluid is turned into its source.
 */
final class FluidCompat {
	private FluidCompat() {
	}

	/** The still fluid of the family {@code fluid} is in: its source if it is a flowing one, the fluid itself otherwise. */
	static Fluid still(Fluid fluid) {
		if (fluid instanceof FlowingFluid flowing && !fluid.isSource(fluid.defaultFluidState())) return flowing.getSource();
		return fluid;
	}
}
