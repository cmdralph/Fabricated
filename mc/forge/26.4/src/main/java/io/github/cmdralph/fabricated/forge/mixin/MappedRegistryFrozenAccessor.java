package io.github.cmdralph.fabricated.forge.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import net.minecraft.core.MappedRegistry;

/** Whether a registry is frozen, which vanilla keeps private ({@link BuiltInRegistriesFreezeMixin}). */
@Mixin(MappedRegistry.class)
public interface MappedRegistryFrozenAccessor {
	@Accessor("frozen")
	boolean fabricated$isFrozen();
}
