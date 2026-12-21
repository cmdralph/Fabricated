package io.github.cmdralph.fabricated.forge.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import io.github.cmdralph.fabricated.diagnostics.CrashDiagnostics;
import net.minecraft.client.Minecraft;
import net.minecraftforge.client.loading.ClientModLoader;

/**
 * A failure of the client's resource reload, which vanilla hands {@code rollbackResourcePacks}: the diagnostics block
 * names the Fabric mods it involves, where the crash Forge 43 reports names none (CORPUS-129: MoreCulling's culling shape
 * hook, as Forge rebuilds the block states' caches before the models are baked, in the first reload).
 *
 * <p>Forge 43's {@code rollbackResourcePacks} goes one of two ways, and this reports a stop only on the one where the
 * game stops. Where every resource pack selected is required, it throws the failure again ({@code Util.throwAsRuntime}),
 * which ends the client's run loop in a crash: the failure goes to the log as a stop. Otherwise it calls
 * {@code clearResourcePacksOnError}, which reloads without the packs and goes on: that is no stop, so the failure
 * writes nothing to the log, and only the mixin failure it names is recorded for the next launch to leave out (APPLY-1,
 * {@link CrashDiagnostics#record}).
 *
 * <p>The first reload's failure while Forge's mod loading is unfinished is the exception to "goes on": the reload
 * without the packs runs mod loading's stages again ({@code ClientModLoader.onResourceReload} runs
 * {@code startModLoading} until {@code finishModLoading} has set {@code loadingComplete}), which stops on what they
 * registered the first time ("Channel {forge:split} already registered"), and that throwable names no mod. So the
 * failure of a reload made while mod loading is unfinished ({@code ClientModLoader.isLoading}) is kept as it is
 * recovered from, and goes to the log with the one the client then stops on, if it does. It is used only while mod
 * loading is still unfinished: once it finishes, no later stop can come from a retry of it, and the kept failure is
 * dropped unread. Both hooks run on the render thread.
 *
 * <p>Left as Forge has it (read in Forge's code, not seen in game): a first reload recovered from (a failure after
 * {@code finishModLoading} has finished, or one whose retry Forge's mod loading refuses as its state is no longer valid)
 * never reaches the callback of the first reload's success, where Forge 43's {@code Minecraft} patch calls
 * {@code ClientModLoader.completeModLoading} and opens the title screen. Forge's event bus stays shut
 * ({@code BusBuilder.startShutdown}, started only there), the screen for mod loading's warnings and errors is not shown,
 * and no screen opens after the loading overlay. That is Forge's own code for any failed first reload it recovers from,
 * with or without Fabric mods, so nothing here changes it.
 */
@Mixin(Minecraft.class)
abstract class MinecraftReloadFailureMixin {
	/** The failure of the first reload made while Forge's mod loading was unfinished, until the client stops on a later one. */
	@Unique
	private static Throwable fabricated$unfinishedLoadingFailure;

	@Inject(method = "rollbackResourcePacks", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/Minecraft;clearResourcePacksOnError(Ljava/lang/Throwable;Lnet/minecraft/network/chat/Component;)V"))
	private void fabricated$recovered(Throwable thrown, CallbackInfo ci) {
		CrashDiagnostics.record(thrown);
		if (!ClientModLoader.isLoading()) {
			fabricated$unfinishedLoadingFailure = null;
		} else if (fabricated$unfinishedLoadingFailure == null) {
			fabricated$unfinishedLoadingFailure = thrown;
		}
	}

	@Inject(method = "rollbackResourcePacks", at = @At(value = "INVOKE", target = "Lnet/minecraft/Util;throwAsRuntime(Ljava/lang/Throwable;)V"))
	private void fabricated$stopped(Throwable thrown, CallbackInfo ci) {
		Throwable earlier = fabricated$unfinishedLoadingFailure;
		fabricated$unfinishedLoadingFailure = null;
		if (earlier != null && ClientModLoader.isLoading()) CrashDiagnostics.stopped(earlier);
		CrashDiagnostics.stopped(thrown);
	}
}
