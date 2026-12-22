package io.github.cmdralph.fabricated.forge.condition;

import java.util.Optional;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;

/**
 * The lookup Minecraft 1.21.1 reads a data pack registry's entries with, which answers for those registries too, with the
 * registries loaded before them beside it: a Fabric resource condition there is tested with these, as Fabric API's module
 * tests the {@code fabric:load_conditions} of such an entry, so it finds nothing in a registry still loading.
 */
public record LoadingLookup(RegistryOps.RegistryInfoLookup entries, HolderLookup.Provider loaded) implements RegistryOps.RegistryInfoLookup {
	@Override
	public <T> Optional<RegistryOps.RegistryInfo<T>> lookup(ResourceKey<? extends Registry<? extends T>> registry) {
		return entries.lookup(registry);
	}
}
