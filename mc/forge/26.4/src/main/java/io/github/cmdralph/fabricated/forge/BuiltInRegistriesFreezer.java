package io.github.cmdralph.fabricated.forge;

import io.github.cmdralph.fabricated.forge.mixin.BuiltInRegistriesBuilderAccessor;
import io.github.cmdralph.fabricated.forge.mixin.BuiltinRegistryBuilderInvoker;

/**
 * Runs vanilla's freeze of the built-in registries for {@link BuiltInRegistriesFreeze}: on 26.4 it is a method of the
 * builder that holds them. Stands in for the invoker of {@code BuiltInRegistries}' own {@code freeze} the versions
 * before it have ({@code renamed_classes}).
 */
public final class BuiltInRegistriesFreezer {
	private BuiltInRegistriesFreezer() {
	}

	public static void fabricated$freeze() {
		((BuiltinRegistryBuilderInvoker) (Object) BuiltInRegistriesBuilderAccessor.fabricated$builder()).fabricated$freeze();
	}
}
