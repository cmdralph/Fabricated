package io.github.cmdralph.fabricated.neoforge.keymapping.mixin;

import java.util.function.Consumer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.InputConstants;

import io.github.cmdralph.fabricated.neoforge.keymapping.KeyMappingContexts;
import net.minecraft.client.KeyMapping;

/**
 * Holds a key's press back from the mappings whose Fabric context is not active, as {@code fabric-key-mapping-api-v1}'s
 * mixin does where a key is set. NeoForge's {@code KeyMapping.set} hands {@code forAllKeyMappings} whether the key is
 * being released, which upstream's hook (on the overload without it) never meets, so the module's plan leaves its
 * hook out. A release reaches every mapping, so none stays held once its context goes inactive. Without the module
 * every mapping takes the press ({@link KeyMappingContexts}).
 */
@Mixin(KeyMapping.class)
abstract class KeyMappingSetMixin {
	@WrapOperation(method = "set", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;forAllKeyMappings(Lcom/mojang/blaze3d/platform/InputConstants$Key;Ljava/util/function/Consumer;Z)V"))
	private static void fabricated$setActiveMappings(InputConstants.Key key, Consumer<KeyMapping> operation, boolean releasing, Operation<Void> original) {
		if (releasing) {
			original.call(key, operation, true);
			return;
		}
		original.call(key, (Consumer<KeyMapping>) mapping -> {
			if (KeyMappingContexts.active(mapping)) operation.accept(mapping);
		}, false);
	}
}
