package net.fabricmc.fabric.mixin.client.keymapping;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.fabric.impl.client.keymapping.KeyMappingDispatch;
import net.minecraft.client.KeyMapping;
import net.minecraftforge.client.settings.KeyMappingLookup;

/**
 * Where Forge picks the key mappings of a key, which {@code KeyMapping.set} and {@code click} ask for: a mapping whose
 * Fabric context is not active is not a candidate for a press ({@link KeyMappingDispatch}). Asked here, a mapping
 * that is left out does not hide the plain mappings behind it, as it would if the press were held back from it after
 * Forge's pick: Forge takes the mappings with an active modifier alone when there are any.
 */
@Mixin(KeyMappingLookup.class)
abstract class KeyMappingLookupMixin {
	@WrapOperation(method = "getAll", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;isActiveAndMatches(Lcom/mojang/blaze3d/platform/InputConstants$Key;)Z"))
	private boolean fabricated$onlyActiveContexts(KeyMapping mapping, InputConstants.Key key, Operation<Boolean> original) {
		return KeyMappingDispatch.accepts(mapping) && original.call(mapping, key);
	}
}
