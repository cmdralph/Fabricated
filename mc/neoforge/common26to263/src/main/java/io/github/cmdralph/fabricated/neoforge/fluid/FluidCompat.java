package io.github.cmdralph.fabricated.neoforge.fluid;

import net.minecraft.world.item.Item;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.fluids.FluidInteractionRegistry;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/** The fluid calls the shared 26.x code makes where 26.4 changed them: fluids with a source and a flowing fluid, buckets, and fluid types. */
public final class FluidCompat {
	private FluidCompat() {
	}

	/** The still fluid of a flowing fluid. */
	public static Fluid stillFluid(FlowingFluid flowing) {
		return flowing.getSource();
	}

	/** The bucket that holds the fluid, or air without one. */
	public static Item bucketItem(Fluid fluid) {
		return fluid.getBucket();
	}

	/** Adds an interaction to each fluid NeoForge knows (it keys them by fluid type, one per source and flowing fluid). */
	public static void addInteractionToEveryFluid(FluidInteractionRegistry.InteractionInformation interaction) {
		for (FluidType type : NeoForgeRegistries.FLUID_TYPES) {
			if (type != NeoForgeMod.EMPTY_TYPE.value()) FluidInteractionRegistry.addInteraction(type, interaction);
		}
	}
}
