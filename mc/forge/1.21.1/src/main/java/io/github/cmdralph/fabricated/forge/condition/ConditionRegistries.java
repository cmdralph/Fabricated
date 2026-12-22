package io.github.cmdralph.fabricated.forge.condition;

import com.mojang.serialization.DynamicOps;

import io.github.cmdralph.fabricated.forge.condition.mixin.ConditionRegistryOpsAccessor;
import io.github.cmdralph.fabricated.forge.resource.mixin.HolderLookupAdapterAccessor;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.RegistryOps;

/**
 * The registries a decode sees, as Fabric API's resource conditions take them on Minecraft 1.21.1: those behind the lookup
 * of a data loader's file, and for a data pack registry's entry those loaded before it ({@link LoadingLookup}).
 */
final class ConditionRegistries {
	private ConditionRegistries() {
	}

	/** Null where the decode sees no registries, or a lookup of another kind. */
	static HolderLookup.Provider of(DynamicOps<?> ops) {
		if (!(ops instanceof RegistryOps<?>)) return null;
		Object lookup = ((ConditionRegistryOpsAccessor) ops).fabricated$conditionRegistries();
		if (lookup instanceof HolderLookupAdapterAccessor adapter) return adapter.fabricated$registries();
		return lookup instanceof LoadingLookup loading ? loading.loaded() : null;
	}
}
