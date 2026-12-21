package io.github.cmdralph.fabricated.forge.transfer;

import net.minecraft.world.level.material.Fluid;

/**
 * What differs in a fluid's identity between Minecraft versions, for {@link FluidUnits}: from 26.4 a fluid and its
 * flowing state are one {@link Fluid} (its source and flowing fluid states), so a fluid stack's fluid is already the
 * still one.
 */
final class FluidCompat {
	private FluidCompat() {
	}

	/** The still fluid of the family {@code fluid} is in: the fluid itself, which holds the source and the flowing states. */
	static Fluid still(Fluid fluid) {
		return fluid;
	}
}
