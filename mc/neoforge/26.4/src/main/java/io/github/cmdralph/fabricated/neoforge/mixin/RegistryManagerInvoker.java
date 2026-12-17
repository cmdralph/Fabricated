package io.github.cmdralph.fabricated.neoforge.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import net.minecraft.core.Registry;
import net.neoforged.neoforge.registries.RegistryManager;

/**
 * NeoForge's open and freeze of a root registry's registries, and its snapshot of the frozen state, which {@code GameData}
 * offered as one public pair before 26.4 and {@code RegistryManager} now keeps to itself.
 */
@Mixin(RegistryManager.class)
public interface RegistryManagerInvoker {
	@Invoker("unfreezeRegistries")
	static void fabricated$unfreezeRegistries(Registry<? extends Registry<?>> root) {
		throw new AssertionError();
	}

	@Invoker("freezeRegistries")
	static void fabricated$freezeRegistries(Registry<? extends Registry<?>> root) {
		throw new AssertionError();
	}

	@Invoker("snapshotSyncedRegistries")
	static void fabricated$snapshotSyncedRegistries() {
		throw new AssertionError();
	}
}
