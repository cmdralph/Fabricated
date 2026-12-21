/*
 * Copyright (c) 2016, 2017, 2018, 2019 FabricMC
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package net.fabricmc.fabric.mixin.client.keymapping;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.platform.InputConstants;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;

import net.fabricmc.fabric.impl.client.keymapping.KeyMappingDispatch;
import net.fabricmc.fabric.impl.client.keymapping.KeyMappingRegistryImpl;

/**
 * Upstream's keyboard hooks on Forge's {@code KeyboardHandler}, which calls the same {@code KeyMapping.set} and
 * {@code click} where a key was pressed: a press that began in a screen goes to the key mappings without a context
 * alone, if the screen closed while it handled the key; the screen's own key event gave the ones with a context their
 * press ({@code KeyMappingBridge}). A release in a screen reaches the key mappings with a context at once, as the
 * screen may take it.
 */
@Mixin(KeyboardHandler.class)
abstract class KeyboardHandlerMixin {
	@WrapOperation(method = "keyPress", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;set(Lcom/mojang/blaze3d/platform/InputConstants$Key;Z)V"))
	private void setNativeKeyMappings(InputConstants.Key key, boolean down, Operation<Void> original, @Local(name = "screen") @Nullable Screen screen) {
		if (!down || screen == null) {
			original.call(key, down);
			return;
		}

		// Vanilla's logic in KeyMapping#set, but only for key mappings that do not have a context.
		// Context aware keys are handled in KeyMappingBridge, from the screen's key event
		KeyMappingDispatch.withoutContext(() -> original.call(key, true));
	}

	@WrapOperation(method = "keyPress", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;click(Lcom/mojang/blaze3d/platform/InputConstants$Key;)V"))
	private void clickNativeKeyMappings(InputConstants.Key key, Operation<Void> original, @Local(name = "screen") @Nullable Screen screen) {
		if (screen == null) {
			original.call(key);
			return;
		}

		// Vanilla's logic in KeyMapping#click, but only for key mappings that do not have a context.
		// Context aware keys are handled in KeyMappingBridge, from the screen's key event
		KeyMappingDispatch.withoutContext(() -> original.call(key));
	}

	@Inject(method = "keyPress", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/FramerateLimitTracker;onInputReceived()V", shift = At.Shift.AFTER))
	private void releaseScreenKeyMappings(long handle, int action, KeyEvent event, CallbackInfo ci) {
		if (action == InputConstants.RELEASE && Minecraft.getInstance().gui.screen() != null) {
			KeyMappingRegistryImpl.onScreenKey(InputConstants.getKey(event), false);
		}
	}
}
