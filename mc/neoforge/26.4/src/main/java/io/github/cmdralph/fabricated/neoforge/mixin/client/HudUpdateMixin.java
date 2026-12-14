package io.github.cmdralph.fabricated.neoforge.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import io.github.cmdralph.fabricated.neoforge.rendering.HudBridge;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Hud;

/**
 * Updates Fabric's HUD elements once per frame, at the end of the HUD's own update, where upstream's HUD mixin does it
 * (that mixin is left out by the Fabric API plan: NeoForge draws the HUD in layers, see {@link HudBridge}).
 */
@Mixin(Hud.class)
abstract class HudUpdateMixin {
	@Inject(method = "update", at = @At("TAIL"))
	private void fabricated$updateFabricElements(DeltaTracker deltaTracker, CallbackInfo ci) {
		HudBridge.update(deltaTracker);
	}
}
