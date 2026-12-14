package io.github.cmdralph.fabricated.neoforge.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import net.minecraft.core.registries.BuiltinRegistryBuilder;

/**
 * Vanilla's freeze of the built-in registries, which runs after Fabric mods' main entrypoints
 * ({@code BuiltInRegistriesFreeze}, CORPUS-32). Minecraft 26.4 keeps it in the builder of the registries, not in
 * {@code BuiltInRegistries}.
 */
@Mixin(BuiltinRegistryBuilder.class)
public interface BuiltinRegistryBuilderInvoker {
	@Invoker("freeze")
	void fabricated$freeze();
}
