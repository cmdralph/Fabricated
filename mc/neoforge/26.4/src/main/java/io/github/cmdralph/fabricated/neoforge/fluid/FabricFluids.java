package io.github.cmdralph.fabricated.neoforge.fluid;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import io.github.cmdralph.fabricated.core.metadata.ModIds;
import io.github.cmdralph.fabricated.loader.FabricatedState;
import net.minecraft.core.Holder;
import net.minecraft.world.level.material.Fluid;

/**
 * Tells a Fabric mod's fluid from every other. NeoForge 26.4 keeps a fluid's behaviour on the fluid itself, where its
 * own defaults (an entity drowns in any fluid, a boat floats in none) differ from Fabric's (only in water, and what the
 * fluid's {@code FabricFluid.FabricProperties} allow). Fabricated answers NeoForge's hooks with Fabric's rules for the
 * fluids of Fabric mods only, so vanilla's, NeoForge's and NeoForge mods' fluids behave as without it.
 *
 * <p>A Fabric mod's fluid is one registered under its id, or one whose class comes from a Fabric mod's jar: a mod may
 * register its fluids under a namespace no mod has for its id.
 */
public final class FabricFluids {
	/** The answer for each fluid, once the fluid is registered (its namespace can name its mod). */
	private static final Map<Fluid, Boolean> OWNERS = new ConcurrentHashMap<>();

	private FabricFluids() {
	}

	/** Whether the fluid is a Fabric mod's: false for a fluid not registered yet. */
	@SuppressWarnings("deprecation")
	public static boolean isFabric(Fluid fluid) {
		Boolean known = OWNERS.get(fluid);
		if (known != null) return known;
		Holder.Reference<Fluid> holder = fluid.builtInRegistryHolder();
		FabricatedState state = FabricatedState.get();
		if (state == null || !holder.isBound()) return false;
		// NeoForge names a mod file's module after its mod.
		String module = fluid.getClass().getModule().getName();
		boolean fabric = state.isFabricMod(ModIds.toNeoForgeId(holder.key().identifier().getNamespace())) || module != null && state.isFabricMod(module);
		OWNERS.put(fluid, fabric);
		return fabric;
	}
}
