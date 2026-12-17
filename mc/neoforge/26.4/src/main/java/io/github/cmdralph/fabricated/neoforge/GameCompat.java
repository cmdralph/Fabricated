package io.github.cmdralph.fabricated.neoforge;

import java.util.function.BiConsumer;
import java.util.stream.Stream;

import io.github.cmdralph.fabricated.neoforge.mixin.MappedRegistryInvoker;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.neoforged.neoforge.registries.callback.ClearCallback;

/**
 * Game methods Minecraft names differently from one version to another, for the code NeoForge's versions share
 * (mc/neoforge/common). These are 26.4's names; 1.21.1 and 1.21.11 to 26.3 have their own.
 */
public final class GameCompat {
	private GameCompat() {
	}

	/** A key's id within its registry. */
	public static Identifier location(ResourceKey<?> key) {
		return key.identifier();
	}

	/** A registry's entries. */
	public static <T> Stream<Holder.Reference<T>> elements(Registry<T> registry) {
		return registry.listElements();
	}

	/** A registry's entry with this id, or null. */
	public static <T> T value(Registry<T> registry, Identifier id) {
		return registry.getValue(id);
	}

	/**
	 * NeoForge's callback for a registry cleared before a snapshot of it is applied; the listener is told whether the
	 * entries went with the ids, which only versions before 26.4 do.
	 */
	public static <T> ClearCallback<T> onClear(BiConsumer<Registry<T>, Boolean> listener) {
		return registry -> listener.accept(registry, false);
	}

	/** Opens a frozen registry for writing again, keeping its tags. */
	public static void unfreeze(MappedRegistry<?> registry) {
		((MappedRegistryInvoker) registry).fabricated$unfreeze(false);
	}

	/** Binds a registry's tags as vanilla's bootstrap freeze does before it freezes the registry: to nothing yet. */
	public static void bindTagsForFreeze(MappedRegistry<?> registry) {
		registry.bindAllTagsToEmpty();
	}

	/** The type of the registries Fabric's resource conditions are evaluated with: the ops' registry getters. */
	public static final Class<?> CONDITION_REGISTRIES = HolderGetter.Provider.class;

	/** The registries a decode with these ops sees, as Fabric's resource conditions take them. */
	public static Object conditionRegistries(RegistryOps<?> ops) {
		return ops.getterProvider;
	}
}
