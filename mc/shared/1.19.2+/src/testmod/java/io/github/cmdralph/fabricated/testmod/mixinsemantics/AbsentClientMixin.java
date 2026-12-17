package io.github.cmdralph.fabricated.testmod.mixinsemantics;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import io.github.cmdralph.fabricated.testmod.AbsentClassTest;

/** Uses a class of the client's where the game is one: a dedicated server lacks it ({@link AbsentClassTest}, CORPUS-132). */
@Mixin(AbsentClassTest.Client.class)
public abstract class AbsentClientMixin {
	@Inject(method = "hooked", at = @At("RETURN"), cancellable = true, remap = false)
	private static void fabricatedTest$hook(CallbackInfoReturnable<String> cir) {
		Object hooked = FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT ? Minecraft.getInstance() : "+hook";
		cir.setReturnValue(cir.getReturnValue() + (hooked instanceof String ? hooked : "+hook"));
	}
}
