package io.github.cmdralph.fabricated.forge.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.mojang.serialization.Lifecycle;

import io.github.cmdralph.fabricated.core.runtime.PlatformIdRegistrations;
import net.minecraft.core.MappedRegistry;
import net.minecraft.resources.ResourceKey;

/**
 * Each entry in Forge's namespace a Fabric mod's entrypoint registers, recorded with the mod (CORPUS-121): Forge
 * registers its own entries in its registration events, after the Fabric mods' main entrypoints, and where a Fabric mod
 * registered one first, Fabric API's registry sync refuses Forge's and the game stops, its error naming only the entry.
 * The diagnostics block and the report then name the mod ({@code KnownLimits.ofRegisteredAgain}). Nothing here changes
 * what is registered.
 */
@Mixin(MappedRegistry.class)
abstract class MappedRegistryPlatformIdsMixin {
	@Inject(method = "register", at = @At("HEAD"))
	private void fabricated$recordPlatformId(ResourceKey<?> key, Object value, Lifecycle lifecycle, CallbackInfoReturnable<?> cir) {
		PlatformIdRegistrations.registered(key.registry().toString(), key.location().toString(), "forge");
	}
}
