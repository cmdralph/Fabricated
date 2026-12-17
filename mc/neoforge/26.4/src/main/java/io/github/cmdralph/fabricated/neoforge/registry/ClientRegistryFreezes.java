package io.github.cmdralph.fabricated.neoforge.registry;

import io.github.cmdralph.fabricated.neoforge.GameCompat;
import io.github.cmdralph.fabricated.neoforge.mixin.RegistryManagerInvoker;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.core.MappedRegistry;

/** Client half of {@link GameDataCompat}: the client's own registries, which a dedicated server doesn't have. */
final class ClientRegistryFreezes {
	private ClientRegistryFreezes() {
	}

	static void unfreeze() {
		RegistryManagerInvoker.fabricated$unfreezeRegistries(BuiltInClientRegistries.REGISTRY);
		GameCompat.unfreeze((MappedRegistry<?>) BuiltInClientRegistries.REGISTRY);
	}

	static void freeze() {
		RegistryManagerInvoker.fabricated$freezeRegistries(BuiltInClientRegistries.REGISTRY);
		((MappedRegistry<?>) BuiltInClientRegistries.REGISTRY).freeze();
	}
}
