package io.github.cmdralph.fabricated.forge.condition;

import com.mojang.serialization.DynamicOps;

import io.github.cmdralph.fabricated.forge.condition.mixin.ConditionRegistryOpsAccessor;
import net.minecraft.core.HolderGetter;
import net.minecraft.resources.RegistryOps;

/** The registries a decode sees, as Fabric API's resource conditions take them on Minecraft 26.4. */
final class ConditionRegistries {
	private ConditionRegistries() {
	}

	/** Null where the decode sees no registries. */
	static HolderGetter.Provider of(DynamicOps<?> ops) {
		return ops instanceof RegistryOps<?> ? ((ConditionRegistryOpsAccessor) ops).fabricated$conditionRegistries() : null;
	}
}
