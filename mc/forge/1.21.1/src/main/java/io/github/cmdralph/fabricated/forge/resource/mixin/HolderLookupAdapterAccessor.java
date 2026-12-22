package io.github.cmdralph.fabricated.forge.resource.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import net.minecraft.core.HolderLookup;

/**
 * The registries behind a decode's lookup, which a Fabric resource condition is tested with (see
 * {@link io.github.cmdralph.fabricated.forge.condition.FabricRecipeConditions}).
 */
@Mixin(targets = "net.minecraft.resources.RegistryOps$HolderLookupAdapter")
public interface HolderLookupAdapterAccessor {
	@Accessor("lookupProvider")
	HolderLookup.Provider fabricated$registries();
}
