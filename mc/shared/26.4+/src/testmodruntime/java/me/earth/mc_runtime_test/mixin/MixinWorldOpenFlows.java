/*
 * Adapted from mc-runtime-test (https://github.com/headlesshq/mc-runtime-test-mod, MIT License, Copyright (c) 2024
 * 3arthqu4ke; the licence is in META-INF/LICENSE_mc-runtime-test and NOTICE): versions/26_3/src/main/java/me/earth/
 * mc_runtime_test/mixin/MixinWorldOpenFlows.java at commit 2f977a54cdc75bd1c61932e38959b235517a0451.
 * Reformatted (tabs, import order) and given a class comment.
 */

package me.earth.mc_runtime_test.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import com.mojang.serialization.Lifecycle;

import net.minecraft.client.gui.screens.worldselection.WorldOpenFlows;

/** Makes every world creation a stable one, so that the game doesn't ask to confirm an experimental world. */
@Mixin(value = WorldOpenFlows.class, priority = 1001)
public class MixinWorldOpenFlows {
	@ModifyVariable(method = "confirmWorldCreation", at = @At("HEAD"), argsOnly = true)
	private static Lifecycle modifyLifecycle(Lifecycle lifecycle) {
		return Lifecycle.stable();
	}
}
