package io.github.cmdralph.fabricated.forge.condition.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import net.minecraft.core.HolderGetter;
import net.minecraft.resources.RegistryOps;

/** What a decode looks registries up in, for the Fabric resource condition of a {@code forge:condition}. */
@Mixin(RegistryOps.class)
public interface ConditionRegistryOpsAccessor {
	@Accessor("getterProvider")
	HolderGetter.Provider fabricated$conditionRegistries();
}
