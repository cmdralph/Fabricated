package io.github.cmdralph.fabricated.testmod;

import java.util.List;

import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * What {@link FluidTest} checks of a Fabric fluid on the NeoForge versions that ask every fluid for a fluid type
 * (up to 26.3): the one Fabricated registers per family, which Fabric's attributes name and light. 26.4 has its own.
 */
final class FluidTypeChecks {
	private FluidTypeChecks() {
	}

	/** Fluids this version needs registered besides the families': none. */
	static void register() {
	}

	static void check(FluidTest.Family dry, FluidTest.Family wet, ServerLevel level, List<String> failed) {
		FluidType type = dry.source.getFluidType();
		if (dry.flowing.getFluidType() != type) failed.add("the flowing fluid has another type");
		if (!dry.id.equals(NeoForgeRegistries.FLUID_TYPES.getKey(type))) failed.add("registered as " + NeoForgeRegistries.FLUID_TYPES.getKey(type));
		if (type.getLightLevel() != 15) failed.add("light " + type.getLightLevel());
		if (!type.getDescriptionId().equals(dry.block.getDescriptionId())) failed.add("description id " + type.getDescriptionId());
		if (!type.getDescription().getString().equals(dry.block.getName().getString())) failed.add("name " + type.getDescription().getString());
		if (FluidTypeCompat.waterLike(type) || !FluidTypeCompat.waterLike(wet.source.getFluidType())) {
			failed.add("water-like: untagged " + FluidTypeCompat.waterLike(type) + ", tagged " + FluidTypeCompat.waterLike(wet.source.getFluidType()));
		}
	}

	/** A pig falling through a column of the untagged fluid moves as through air where NeoForge's movement for mod fluids applies (26.2 and later). */
	static void checkFall(double fell, List<String> failed) {
		// About 4 blocks through air in 10 ticks; none where NeoForge's movement for mod fluids applies (26.2 and later).
		if (fell < 2.0) failed.add("a pig fell " + fell + " blocks through the fluid in 10 ticks");
	}
}
