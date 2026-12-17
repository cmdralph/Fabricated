package io.github.cmdralph.fabricated.neoforge.fluid;

import net.neoforged.bus.api.IEventBus;

/**
 * What lets NeoForge handle Fabric mods' fluids on the versions where it asks every fluid for a fluid type
 * ({@link FabricFluidType}); 26.4 moved fluid behaviour onto the fluids and needs none of it.
 */
public final class FabricFluidCompat {
	private FabricFluidCompat() {
	}

	/** Registers a fluid type for each Fabric fluid registered by the end of NeoForge's registration events. */
	public static void register(IEventBus modBus) {
		FabricFluidType.register(modBus);
	}

	/** Registers the fluid types of the Fabric fluids registered later, while the registries are open again. */
	public static void registerLate() {
		FabricFluidType.registerLate();
	}
}
