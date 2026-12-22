package io.github.cmdralph.fabricated.forgetest.mixin.twin;

import java.util.Map;
import java.util.function.Supplier;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import com.google.common.collect.ImmutableMap;
import com.mojang.serialization.Codec;

import io.github.cmdralph.fabricated.forgetest.ForgeDataPackRegistriesTest;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceKey;

/**
 * A second copy of the data pack registries with a registry of its own, by a mixin and a handler of the same names as
 * {@link io.github.cmdralph.fabricated.forgetest.mixin.RegistryAccessCopyMixin}'s in another package, as BCLib 2.1 has two
 * {@code RegistryAccessMixin}s with a {@code together_addRegistry} each: both have to apply (CORPUS-131).
 */
@Mixin(RegistryAccess.class)
public interface RegistryAccessCopyMixin {
	@ModifyArg(method = "<clinit>", at = @At(value = "INVOKE", target = "Lnet/minecraft/Util;make(Ljava/util/function/Supplier;)Ljava/lang/Object;"))
	private static Supplier<Map<ResourceKey<? extends Registry<?>>, RegistryAccess.RegistryData<?>>> fabricatedForgeTest$copy(
			Supplier<Map<ResourceKey<? extends Registry<?>>, RegistryAccess.RegistryData<?>>> vanilla) {
		return () -> {
			ImmutableMap.Builder<ResourceKey<? extends Registry<?>>, RegistryAccess.RegistryData<?>> builder = ImmutableMap.builder();
			// A copy as BCLib's is made, of what the map holds as the class loads, its own registry first.
			builder.put(ForgeDataPackRegistriesTest.ADDED_TOO, new RegistryAccess.RegistryData<>(ForgeDataPackRegistriesTest.ADDED_TOO, Codec.STRING, null));
			builder.putAll(vanilla.get());
			return builder.build();
		};
	}
}
