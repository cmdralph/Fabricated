/*
 * Adapted from mc-runtime-test (https://github.com/headlesshq/mc-runtime-test-mod, MIT License, Copyright (c) 2024
 * 3arthqu4ke; the licence is in META-INF/LICENSE_mc-runtime-test and NOTICE): versions/26_3/src/main/java/me/earth/
 * mc_runtime_test/mixin/ICreateWorldScreen.java at commit 2f977a54cdc75bd1c61932e38959b235517a0451.
 * Reformatted (tabs, import order) and given a class comment.
 */

package me.earth.mc_runtime_test.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;

/** Calls the world creation screen's Create button's action. */
@Mixin(CreateWorldScreen.class)
public interface ICreateWorldScreen {
	@Invoker("onCreate")
	void invokeOnCreate();
}
