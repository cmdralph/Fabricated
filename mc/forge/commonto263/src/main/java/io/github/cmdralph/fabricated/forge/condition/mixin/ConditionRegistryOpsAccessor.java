package io.github.cmdralph.fabricated.forge.condition.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import net.minecraft.resources.RegistryOps;

/** What a decode looks registries up in, for the Fabric resource condition of a {@code forge:condition}. */
@Mixin(RegistryOps.class)
public interface ConditionRegistryOpsAccessor {
	@Accessor("lookupProvider")
	RegistryOps.RegistryInfoLookup fabricated$conditionRegistries();
}
