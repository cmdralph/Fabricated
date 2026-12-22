package io.github.cmdralph.fabricated.forge.condition;

import com.mojang.serialization.DynamicOps;

import io.github.cmdralph.fabricated.forge.condition.mixin.ConditionRegistryOpsAccessor;
import net.minecraft.resources.RegistryOps;

/** The registries a decode sees, as Fabric API's resource conditions take them on Minecraft 1.21.11 to 26.3. */
final class ConditionRegistries {
	private ConditionRegistries() {
	}

	/** Null where the decode sees no registries. */
	static RegistryOps.RegistryInfoLookup of(DynamicOps<?> ops) {
		return ops instanceof RegistryOps<?> ? ((ConditionRegistryOpsAccessor) ops).fabricated$conditionRegistries() : null;
	}
}
