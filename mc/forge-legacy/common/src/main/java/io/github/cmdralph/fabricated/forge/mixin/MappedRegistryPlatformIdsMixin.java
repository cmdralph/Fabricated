package io.github.cmdralph.fabricated.forge.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import io.github.cmdralph.fabricated.core.runtime.PlatformIdRegistrations;
import net.minecraft.core.MappedRegistry;
import net.minecraft.resources.ResourceKey;

/**
 * Each entry in Forge's namespace registered while a Fabric mod's entrypoint runs, recorded with the mod and the call's
 * frames, from this handler down (CORPUS-121): Forge registers its own entries in its registration events, after the
 * Fabric mods' main entrypoints, and where a Fabric mod registered one first, Fabric API's registry sync refuses Forge's
 * and the game stops, its error naming only the entry. The diagnostics block and the report then name the mod whose
 * code registered it ({@code KnownLimits.ofRegisteredAgain}). Nothing here changes what is registered.
 */
@Mixin(MappedRegistry.class)
abstract class MappedRegistryPlatformIdsMixin {
	// A @ModifyVariable allocates no callback info, and nothing is built unless a Fabric mod's entrypoint runs: this runs
	// at every registration, all game long.
	@ModifyVariable(method = "register", at = @At("HEAD"), argsOnly = true)
	private ResourceKey<?> fabricated$recordPlatformId(ResourceKey<?> key) {
		if (PlatformIdRegistrations.recording()) PlatformIdRegistrations.registered(key.registry().toString(), key.location().toString(), "forge");
		return key;
	}
}
