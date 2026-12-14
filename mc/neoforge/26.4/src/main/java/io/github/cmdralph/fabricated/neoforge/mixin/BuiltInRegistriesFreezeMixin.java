package io.github.cmdralph.fabricated.neoforge.mixin;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import io.github.cmdralph.fabricated.neoforge.registry.BuiltInRegistriesFreeze;
import net.minecraft.core.WritableRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.BuiltinRegistryBuilder;

/**
 * Vanilla's bootstrap freezes the built-in registries without running {@code freeze} while Fabric mods' main entrypoints
 * are still to run: it runs after them, as on Fabric ({@link BuiltInRegistriesFreeze}, CORPUS-32). The client's own
 * registries (a second builder) are frozen as vanilla freezes them: Fabric mods register in them from the client
 * entrypoints, which open them ({@code GameDataCompat}).
 */
@Mixin(BuiltinRegistryBuilder.class)
abstract class BuiltInRegistriesFreezeMixin {
	@Shadow
	@Final
	private WritableRegistry<WritableRegistry<?>> registry;

	@WrapOperation(method = "bootStrap", at = @At(value = "INVOKE", target = "Lnet/minecraft/core/registries/BuiltinRegistryBuilder;freeze()V"))
	private void fabricated$freezeAfterMainEntrypoints(BuiltinRegistryBuilder builder, Operation<Void> original) {
		if ((Object) registry != BuiltInRegistries.REGISTRY || !BuiltInRegistriesFreeze.deferBootstrapFreeze()) original.call(builder);
	}
}
