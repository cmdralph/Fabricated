/*
 * Adapted from mc-runtime-test (https://github.com/headlesshq/mc-runtime-test-mod, MIT License, Copyright (c) 2024
 * 3arthqu4ke; the licence is in META-INF/LICENSE_mc-runtime-test and NOTICE): versions/26_3/src/main/java/me/earth/
 * mc_runtime_test/mixin/MixinMinecraft.java at commit 2f977a54cdc75bd1c61932e38959b235517a0451. Reformatted (tabs,
 * import order) and given a class comment. The game tests' runner and tracker are left out, and the redundant second
 * overlay check is dropped; the log lines and the order of the stop are upstream's.
 */

package me.earth.mc_runtime_test.mixin;

import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import me.earth.mc_runtime_test.McRuntimeTest;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.SectionPos;

/**
 * Creates a singleplayer world once the game's loading overlay is gone, waits for the chunk around the player to load and
 * for the player to tick 100 times, then stops the integrated server and the game, which exits with status 0.
 */
@Mixin(Minecraft.class)
public abstract class MixinMinecraft {
	@Shadow
	@Final
	private static Logger LOGGER;
	@Shadow
	public LocalPlayer player;
	@Shadow
	public ClientLevel level;
	@Shadow
	private IntegratedServer singleplayerServer;
	@Shadow
	private volatile boolean running;

	@Unique
	private boolean mcRuntimeTest$startedLoadingSPWorld = false;
	@Unique
	private boolean mcRuntimeTest$worldCreationStarted = false;

	@Shadow
	public abstract void disconnectWithProgressScreen();

	@Shadow
	@Final
	public Gui gui;

	@Inject(method = "tick", at = @At("HEAD"))
	private void tickHook(CallbackInfo ci) {
		if (!McRuntimeTest.tickHook()) {
			return;
		}

		if (gui.overlay() == null) {
			if (!mcRuntimeTest$startedLoadingSPWorld) {
				CreateWorldScreen.openFresh(Minecraft.class.cast(this), null);
				mcRuntimeTest$startedLoadingSPWorld = true;
			} else if (!mcRuntimeTest$worldCreationStarted && gui.screen() instanceof ICreateWorldScreen createWorldScreen) {
				createWorldScreen.invokeOnCreate();
				mcRuntimeTest$worldCreationStarted = true;
			}
		} else {
			LOGGER.info("Waiting for overlay to disappear...");
		}

		if (player != null && level != null) {
			if (gui.screen() == null) {
				if (!level.getChunk(SectionPos.blockToSectionCoord(player.getBlockX()), SectionPos.blockToSectionCoord(player.getBlockZ())).isEmpty()) {
					if (player.tickCount < 100) {
						LOGGER.info("Waiting " + (100 - player.tickCount) + " ticks before testing...");
					} else {
						LOGGER.info("Successfully finished.");
						mcRuntime$stop();
					}
				} else {
					LOGGER.info("Players chunk not yet loaded, " + player + ": cores: " + Runtime.getRuntime().availableProcessors()
							+ ", server running: " + (singleplayerServer == null ? "null" : singleplayerServer.isRunning()));
				}
			} else {
				LOGGER.info("Screen not yet null: " + gui.screen());
				if (McRuntimeTest.CLOSE_ANY_SCREEN || McRuntimeTest.CLOSE_CREATE_WORLD_SCREEN && gui.screen() instanceof CreateWorldScreen) {
					LOGGER.info("Closing screen");
					gui.setScreen(null);
				}
			}
		} else {
			LOGGER.info("Waiting for player to load...");
		}
	}

	@Unique
	private void mcRuntime$stop() {
		IntegratedServer server = singleplayerServer;
		if (server != null) {
			server.halt(true);
			disconnectWithProgressScreen();
		}

		running = false;
	}
}
