package io.github.cmdralph.fabricated.forge.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import io.github.cmdralph.fabricated.diagnostics.CrashDiagnostics;
import net.minecraft.client.Minecraft;

/**
 * The failure of the client's resource reload, which vanilla hands {@code rollbackResourcePacks} and Forge 43 doesn't
 * survive (it runs mod loading's last stages again and stops on that): the diagnostics block names the Fabric mods it
 * involves there, where the crash Forge then reports names none (CORPUS-129: MoreCulling's culling shape hook, as Forge
 * rebuilds the block states' caches before the models are baked). Nothing changes what the client does.
 */
@Mixin(Minecraft.class)
abstract class MinecraftReloadFailureMixin {
	@Inject(method = "rollbackResourcePacks", at = @At("HEAD"))
	private void fabricated$diagnose(Throwable thrown, CallbackInfo ci) {
		CrashDiagnostics.stopped(thrown);
	}
}
