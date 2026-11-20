package io.github.cmdralph.fabricated.forgetest.mixin;

import java.util.Map;
import java.util.function.Supplier;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import com.google.common.collect.ImmutableMap;

import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceKey;

/**
 * Vanilla's map of the data pack registries replaced with a copy, as BCLib 2.1's mixin replaces it to add its surface
 * rules' registry (CORPUS-128): the copy is made as {@code RegistryAccess} loads, before Forge adds its own data pack
 * registries to the map it keeps ({@code ForgeDataPackRegistriesTest}).
 */
@Mixin(RegistryAccess.class)
public interface RegistryAccessCopyMixin {
	@ModifyArg(method = "<clinit>", at = @At(value = "INVOKE", target = "Lnet/minecraft/Util;make(Ljava/util/function/Supplier;)Ljava/lang/Object;"))
	private static Supplier<Map<ResourceKey<? extends Registry<?>>, RegistryAccess.RegistryData<?>>> fabricatedForgeTest$copy(
			Supplier<Map<ResourceKey<? extends Registry<?>>, RegistryAccess.RegistryData<?>>> vanilla) {
		return () -> {
			ImmutableMap.Builder<ResourceKey<? extends Registry<?>>, RegistryAccess.RegistryData<?>> builder = ImmutableMap.builder();
			// A copy as BCLib's is made, of what the map holds as the class loads; BCLib adds its own registry to it, which
			// needs a built-in registry of its own too, so this copy adds nothing.
			builder.putAll(vanilla.get());
			return builder.build();
		};
	}
}
