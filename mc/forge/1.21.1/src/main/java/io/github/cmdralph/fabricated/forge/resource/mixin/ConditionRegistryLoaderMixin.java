package io.github.cmdralph.fabricated.forge.resource.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;

import io.github.cmdralph.fabricated.forge.condition.LoadingLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.RegistryDataLoader;
import net.minecraft.resources.RegistryOps;

/** The lookup of a data pack registry's entries keeps the registries loaded before them (see {@link LoadingLookup}). */
@Mixin(RegistryDataLoader.class)
abstract class ConditionRegistryLoaderMixin {
	@ModifyReturnValue(method = "createContext", at = @At("RETURN"))
	private static RegistryOps.RegistryInfoLookup fabricated$keepLoadedRegistries(RegistryOps.RegistryInfoLookup entries, RegistryAccess loaded) {
		return new LoadingLookup(entries, loaded);
	}
}
