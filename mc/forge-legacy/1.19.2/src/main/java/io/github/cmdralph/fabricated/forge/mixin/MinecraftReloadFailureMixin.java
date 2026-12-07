package io.github.cmdralph.fabricated.forge.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import io.github.cmdralph.fabricated.diagnostics.CrashDiagnostics;
import net.minecraft.client.Minecraft;

/**
 * A failure of the client's resource reload, which vanilla hands {@code rollbackResourcePacks}: the diagnostics block
 * names the Fabric mods it involves, where the crash Forge 43 reports names none (CORPUS-129: MoreCulling's culling shape
 * hook, as Forge rebuilds the block states' caches before the models are baked, in the first reload). Forge 43's
 * {@code rollbackResourcePacks} throws the failure again where every resource pack selected is required, which stops the
 * client, and otherwise reloads without the others. The first reload's failure before Forge's mod loading has finished
 * stops the client either way: the reload without the packs runs mod loading's stages again
 * ({@code ClientModLoader.onResourceReload}), which stops on what they registered the first time ("Channel
 * {forge:split} already registered"). A later reload's failure is rolled back as on vanilla, the client going on without
 * the packs it can drop and stopping where it can drop none; so is the first reload's after mod loading finished, though
 * Forge's loading is then never completed: the first reload's callback on success, which a failure skips, calls
 * {@code ClientModLoader.completeModLoading}, which starts Forge's event bus, and then opens the title screen (read in
 * Forge's code, not seen in game). The block goes to the log for a failure naming a Fabric mod, the client going on or
 * not, once for each mod and mixin or class it names first and at most 16 blocks in all ({@code CrashDiagnostics.log});
 * a failure naming none writes nothing. Nothing changes what the client does.
 */
@Mixin(Minecraft.class)
abstract class MinecraftReloadFailureMixin {
	@Inject(method = "rollbackResourcePacks", at = @At("HEAD"))
	private void fabricated$diagnose(Throwable thrown, CallbackInfo ci) {
		CrashDiagnostics.stopped(thrown);
	}
}
