package io.github.cmdralph.fabricated.testmod.mixin;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import io.github.cmdralph.fabricated.testmod.BootstrapContent;
import net.minecraft.core.WritableRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.BuiltinRegistryBuilder;

/**
 * Builds content as vanilla's bootstrap creates the registries' contents, before any mod is constructed (CORPUS-31), as
 * BetterNether's entity types are built when its mixin into {@code DefaultAttributes} first loads their class; and sees
 * when the built-in registries are frozen, as Wover's mixin into their freeze does (CORPUS-32). From Minecraft 26.4 both
 * are in the builder of the built-in registries, which a client has a second one of, for its own registries.
 */
@Mixin(BuiltinRegistryBuilder.class)
public abstract class BuiltInRegistriesMixin {
	@Shadow
	@Final
	private WritableRegistry<WritableRegistry<?>> registry;

	@Inject(method = "createContents", at = @At("TAIL"))
	private void fabricatedTest$buildContent(CallbackInfo ci) {
		if (registry == BuiltInRegistries.REGISTRY) BootstrapContent.build();
	}

	@Inject(method = "freeze", at = @At("HEAD"))
	private void fabricatedTest$frozen(CallbackInfo ci) {
		if (registry == BuiltInRegistries.REGISTRY) BootstrapContent.frozen();
	}
}
