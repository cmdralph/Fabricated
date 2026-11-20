package io.github.cmdralph.fabricated.forge;

import java.util.Map;

import io.github.cmdralph.fabricated.core.mixin.DataPackRegistryMap;
import io.github.cmdralph.fabricated.forge.mixin.DataPackRegistriesHooksAccessor;

/**
 * Forge 43's map of the data pack registries kept where a Fabric mod's mixin replaced it with a copy (CORPUS-128):
 * {@code RegistryAccess}'s initializer hands the map it assigns here first ({@code DataPackRegistryMap.transform} in
 * core, from Fabricated's Mixin extension), and gets what {@link DataPackRegistryMap#kept} gives back.
 */
public final class DataPackRegistries {
	/** The view of Forge's map {@code DataPackRegistriesHooks.grabBuiltinRegistries} returned, once it has. */
	private static volatile Map<Object, Object> forgesView;

	private DataPackRegistries() {
	}

	/** The view {@code grabBuiltinRegistries} returned ({@code DataPackRegistriesHooksMixin}). */
	public static void viewed(Map<Object, Object> view) {
		forgesView = view;
	}

	/** What {@code RegistryAccess}'s initializer assigns in place of {@code assigned}. */
	public static Map<Object, Object> kept(Map<Object, Object> assigned) {
		return DataPackRegistryMap.kept(assigned, forgesView, DataPackRegistriesHooksAccessor.fabricated$registries());
	}
}
