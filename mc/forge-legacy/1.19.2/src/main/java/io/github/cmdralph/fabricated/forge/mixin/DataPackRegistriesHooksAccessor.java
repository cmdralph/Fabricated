package io.github.cmdralph.fabricated.forge.mixin;

import java.util.Map;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import net.minecraftforge.registries.DataPackRegistriesHooks;

/** Forge 43's map of the data pack registries, which {@code DataPackRegistries} adds a Fabric mod's entries to (CORPUS-128). */
@Mixin(value = DataPackRegistriesHooks.class, remap = false)
public interface DataPackRegistriesHooksAccessor {
	@Accessor(value = "REGISTRY_ACCESS_REGISTRIES_COPY", remap = false)
	static Map<Object, Object> fabricated$registries() {
		throw new AssertionError();
	}
}
