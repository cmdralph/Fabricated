/*
 * Adapted from mc-runtime-test (https://github.com/headlesshq/mc-runtime-test-mod, MIT License, Copyright (c) 2024
 * 3arthqu4ke; the licence is in META-INF/LICENSE_mc-runtime-test and NOTICE): api/src/main/java/me/earth/mc_runtime_test/
 * McRuntimeTest.java at commit 2f977a54cdc75bd1c61932e38959b235517a0451. Changed: the game tests' settings are left out,
 * as this mod runs none.
 */

package me.earth.mc_runtime_test;

/**
 * The controller class of Fabricated's stand-in for mc-runtime-test, which CI's client runs start the game with where
 * upstream has no build for the game's version: the mod's mixins ask it before each hook, so that a mod can change what
 * they do with a mixin of its own into these methods (the test mod's ClientHold does, with
 * {@code McRuntimeTestTickHookMixin}), as upstream's class invites.
 */
public class McRuntimeTest {
	/** Closes the CreateWorldScreen if the player and the world have been loaded. */
	public static final boolean CLOSE_CREATE_WORLD_SCREEN = Boolean.parseBoolean(System.getProperty("McRuntimeGameCloseCreateWorldScreen", "true"));
	/** The same for any screen shown after the player and the world have been loaded. */
	public static final boolean CLOSE_ANY_SCREEN = Boolean.parseBoolean(System.getProperty("McRuntimeGameTestCloseAnyScreen", "false"));

	/**
	 * The hook in the game's setScreen: if an error screen is shown the game exits, if the death screen is shown the player
	 * respawns. A mixin into this method returning {@code false} adds behaviour of its own instead.
	 *
	 * @return {@code true} if this hook is to be used
	 */
	public static boolean screenHook() {
		return true;
	}

	/**
	 * The hook in the game's tick: it creates a singleplayer world, waits for the chunk around the player to load and for
	 * the player to tick 100 times, then quits the game. A mixin into this method returning {@code false} adds behaviour of
	 * its own instead.
	 *
	 * @return {@code true} if this hook is to be used
	 */
	public static boolean tickHook() {
		return true;
	}
}
