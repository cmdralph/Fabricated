package io.github.cmdralph.fabricated.forgetest.mixin;

import com.mojang.serialization.Lifecycle;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import io.github.cmdralph.fabricated.forgetest.ForgeDataPackRegistriesTest;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.WritableRegistry;
import net.minecraft.data.BuiltinRegistries;
import net.minecraft.resources.ResourceKey;

/** A mod's own built-in registry, added before vanilla's as BCLib 2.1 adds its biomes' ({@code ForgeDataPackRegistriesTest}). */
@Mixin(BuiltinRegistries.class)
abstract class BuiltinRegistriesAddMixin {
	@Shadow
	@Final
	private static WritableRegistry<WritableRegistry<?>> WRITABLE_REGISTRY;

	@Inject(method = "<clinit>", at = @At(value = "INVOKE", ordinal = 0,
			target = "Lnet/minecraft/data/BuiltinRegistries;registerSimple(Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/data/BuiltinRegistries$RegistryBootstrap;)Lnet/minecraft/core/Registry;"))
	private static void fabricatedForgeTest$add(CallbackInfo ci) {
		fabricatedForgeTest$register(ForgeDataPackRegistriesTest.ADDED);
		fabricatedForgeTest$register(ForgeDataPackRegistriesTest.ADDED_TOO);
	}

	@Unique
	@SuppressWarnings({"unchecked", "rawtypes"})
	private static void fabricatedForgeTest$register(ResourceKey<Registry<String>> key) {
		MappedRegistry<String> added = new MappedRegistry<>(key, Lifecycle.stable(), null);
		WRITABLE_REGISTRY.register((ResourceKey) key, added, Lifecycle.stable());
		BuiltinRegistries.register(added, ForgeDataPackRegistriesTest.ENTRY, "a mod's own");
	}
}
