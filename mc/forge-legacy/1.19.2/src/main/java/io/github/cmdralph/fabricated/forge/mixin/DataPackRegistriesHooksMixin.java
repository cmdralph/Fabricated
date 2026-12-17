package io.github.cmdralph.fabricated.forge.mixin;

import java.util.Map;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.google.common.collect.ImmutableMap;

import io.github.cmdralph.fabricated.forge.DataPackRegistries;
import net.minecraftforge.registries.DataPackRegistriesHooks;

/**
 * The view of Forge 43's map of the data pack registries that {@code RegistryAccess}'s initializer gets, for
 * {@link DataPackRegistries}, which keeps it where a Fabric mod's mixin replaced it with a copy (CORPUS-128).
 */
@Mixin(value = DataPackRegistriesHooks.class, remap = false)
abstract class DataPackRegistriesHooksMixin {
	@SuppressWarnings("unchecked")
	@Inject(method = "grabBuiltinRegistries", at = @At("RETURN"), remap = false)
	private static void fabricated$viewed(ImmutableMap.Builder<?, ?> builder, CallbackInfoReturnable<Map<?, ?>> cir) {
		DataPackRegistries.viewed((Map<Object, Object>) cir.getReturnValue());
	}
}
