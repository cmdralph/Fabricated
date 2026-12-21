package io.github.cmdralph.fabricated.forge.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.BuiltinRegistryBuilder;

/** The builder that holds the built-in registries and freezes them, which vanilla keeps private ({@code BuiltInRegistriesFreezer}). */
@Mixin(BuiltInRegistries.class)
public interface BuiltInRegistriesBuilderAccessor {
	@Accessor("BUILDER")
	static BuiltinRegistryBuilder fabricated$builder() {
		throw new AssertionError();
	}
}
