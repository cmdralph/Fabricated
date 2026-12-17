package io.github.cmdralph.fabricated.neoforge.mixin;

import org.spongepowered.asm.mixin.Mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import io.github.cmdralph.fabricated.neoforge.registry.BuiltInRegistriesFreeze;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.neoforged.neoforge.registries.RegistryManager;

/**
 * NeoForge's first freeze of the built-in registries after Fabric mods' main entrypoints runs vanilla's
 * {@code freeze} first, if the bootstrap's waits for them ({@link BuiltInRegistriesFreeze}, CORPUS-32). The registries
 * of the client ({@code BuiltInClientRegistries}) are frozen by the same method and are left to it.
 */
@Mixin(RegistryManager.class)
abstract class RegistryManagerFreezeMixin {
	@WrapMethod(method = "freezeRegistries")
	private static void fabricated$freezeBuiltInRegistries(Registry<? extends Registry<?>> root, Operation<Void> original) {
		if (root == BuiltInRegistries.REGISTRY) {
			BuiltInRegistriesFreeze.freezeData(() -> original.call(root));
		} else {
			original.call(root);
		}
	}
}
