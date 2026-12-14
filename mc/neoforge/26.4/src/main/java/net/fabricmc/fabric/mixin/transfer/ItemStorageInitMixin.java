package net.fabricmc.fabric.mixin.transfer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.fabricmc.fabric.api.transfer.v1.item.ItemStorage;
import net.fabricmc.fabric.impl.transfer.TransferApiImpl;

/**
 * Runs upstream's transfer initialisation (its {@code main} entrypoint, which Fabricated does not run for a native
 * module) when {@code ItemStorage} is first used. Fabricated's transfer bridge touches {@code ItemStorage.SIDED} while the
 * mod is constructed, before any other mod can register a fallback, so upstream's fallbacks come first as they do
 * on Fabric. Only {@code ItemStorage} has the hook: the initialisation is synchronized, and a second class initialiser
 * calling it could deadlock against this one.
 */
@Mixin(ItemStorage.class)
abstract class ItemStorageInitMixin {
	@Inject(method = "<clinit>", at = @At("TAIL"))
	private static void fabricated$initTransferApi(CallbackInfo ci) {
		TransferApiImpl.init();
	}
}
