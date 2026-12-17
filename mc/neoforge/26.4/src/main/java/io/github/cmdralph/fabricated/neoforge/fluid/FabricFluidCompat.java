package io.github.cmdralph.fabricated.neoforge.fluid;

import net.neoforged.bus.api.IEventBus;

/**
 * Nothing to register on 26.4, where NeoForge keeps a fluid's behaviour on the fluid itself instead of on a fluid type
 * a mod must register. Fabricated answers those hooks for Fabric mods' fluids from its mixins in
 * {@code net.fabricmc.fabric.mixin.block.fluid} (see {@link FabricFluids}).
 */
public final class FabricFluidCompat {
	private FabricFluidCompat() {
	}

	public static void register(IEventBus modBus) {
	}

	public static void registerLate() {
	}
}
