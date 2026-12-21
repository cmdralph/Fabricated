package io.github.cmdralph.fabricated.forgetest;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingContext;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraftforge.client.event.ScreenEvent;

/**
 * Native fabric-key-mapping-api-v1 on Forge 66 and 67 (KEYMAP-3), with Fabric API's jar and without it: a key mapping
 * the test mod registers from its client entrypoint, as Fabric mods register theirs, must be in the game's options once
 * the game has started, its category sorted after the game's; registering it twice, or once Forge's key mapping event
 * has added the key mappings, must throw as upstream's does; and it must have the key CI's options file saved for it
 * (ci/forge/smoke-client.sh), which Forge reads again once mods have loaded. Key mappings registered with a context
 * take a press only while it is active, hold a release whatever it is, and conflict as their contexts say. A key or a
 * mouse button pressed in a screen, as Forge's screen events post it before the screen's own handling, reaches them
 * the same way, except while the controls screen waits for the key to give a mapping. Client only: the class names
 * client classes.
 */
public final class ForgeKeyMappingTest {
	/** A context a check switches on and off: its key mappings take presses while it is on. */
	private static final class Switch implements KeyMappingContext {
		boolean active;

		@Override
		public boolean isActive(Minecraft client) {
			return active;
		}

		@Override
		public boolean conflicts(KeyMappingContext other) {
			return other == this;
		}
	}

	private static final Switch SWITCH = new Switch();
	/** The mouse button of the mapping a click in a screen is posted for: the eighth, one no game mapping has by default. */
	private static final int MOUSE_BUTTON = 7;

	private static KeyMapping key;
	private static KeyMapping inGame;
	private static KeyMapping inScreen;
	private static KeyMapping switched;
	private static KeyMapping screenKey;
	private static KeyMapping screenMouse;
	private static String failure;

	private ForgeKeyMappingTest() {
	}

	/** From the client entrypoint. */
	public static void register() {
		KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(ForgeTestMod.NAMESPACE, "checks"));
		KeyMapping mapping = new KeyMapping("key.fabricated_forge_testmod.check", InputConstants.KEY_J, category);
		if (KeyMappingHelper.registerKeyMapping(mapping) != mapping) failure = "registering didn't return the key mapping";
		try {
			KeyMappingHelper.registerKeyMapping(mapping);
			failure = "registering it twice didn't throw";
		} catch (IllegalArgumentException expected) {
			// As upstream.
		}
		key = mapping;
		// The two contexts of the game's states share a key, and a custom one another.
		inGame = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.fabricated_forge_testmod.in_game", InputConstants.KEY_F13, category), KeyMappingContext.IN_GAME);
		inScreen = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.fabricated_forge_testmod.in_screen", InputConstants.KEY_F13, category), KeyMappingContext.IN_SCREEN);
		switched = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.fabricated_forge_testmod.switched", InputConstants.KEY_F14, category), SWITCH);
		// The two a press in a screen is posted for, one of the keyboard and one of the mouse, in the same switched context.
		screenKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.fabricated_forge_testmod.screen_key", InputConstants.KEY_F15, category), SWITCH);
		screenMouse = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.fabricated_forge_testmod.screen_mouse", InputConstants.Type.MOUSE, MOUSE_BUTTON, category), SWITCH);
	}

	/** Once the integrated server ticks, the game started: the checks run on the render thread. */
	public static void check() {
		if (key != null) Minecraft.getInstance().execute(ForgeKeyMappingTest::checkNow);
	}

	private static void checkNow() {
		Minecraft client = Minecraft.getInstance();
		List<String> failed = new ArrayList<>();
		if (failure != null) failed.add(failure);
		KeyMapping[] all = client.options.keyMappings;
		if (!Arrays.asList(all).contains(key)) failed.add("the game's options don't list it");
		try {
			Arrays.sort(all.clone());
			if (key.compareTo(client.options.keyUp) <= 0) failed.add("its category doesn't sort after the game's");
		} catch (RuntimeException e) {
			failed.add("the controls screen's sort threw " + e);
		}
		try {
			// Upstream checks for the options first, so this is refused as late, not as a duplicate.
			KeyMappingHelper.registerKeyMapping(key);
			failed.add("registering once Forge's event added the key mappings didn't throw");
		} catch (IllegalStateException expected) {
			// As upstream.
		} catch (IllegalArgumentException e) {
			failed.add("registering once Forge's event added the key mappings was refused as a duplicate, not as late");
		}
		InputConstants.Key saved = InputConstants.getKey("key.keyboard.k");
		InputConstants.Key bound = KeyMappingHelper.getBoundKeyOf(key);
		if (!saved.equals(bound)) failed.add("bound to " + bound.getName() + ", not the key saved for it, " + saved.getName());
		try {
			checkContexts(client, failed);
		} catch (RuntimeException e) {
			failed.add("the contexts' checks threw " + e);
		}
		if (failed.isEmpty()) ForgeTestMod.LOGGER.info("FABRICATED-TEST key mapping OK");
		else ForgeTestMod.LOGGER.error("FABRICATED-TEST key mapping FAILED: {}", String.join("; ", failed));
	}

	/**
	 * Presses and releases the keys as the game's input does. The game has started, but a screen (the level loading one)
	 * may still be open: the mapping whose context matches the game's state must take the press, the other must not.
	 */
	private static void checkContexts(Minecraft client, List<String> failed) {
		boolean screenOpen = client.gui.screen() != null;
		KeyMapping active = screenOpen ? inScreen : inGame;
		KeyMapping inactive = screenOpen ? inGame : inScreen;
		String state = screenOpen ? "a screen is open" : "no screen is open";
		InputConstants.Key f13 = InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_F13);
		KeyMapping.set(f13, true);
		KeyMapping.click(f13);
		if (!active.isDown() || !active.consumeClick()) failed.add("a press didn't reach the " + (screenOpen ? "IN_SCREEN" : "IN_GAME") + " mapping while " + state);
		if (inactive.isDown() || inactive.consumeClick()) failed.add("a press reached the " + (screenOpen ? "IN_GAME" : "IN_SCREEN") + " mapping while " + state);
		KeyMapping.set(f13, false);
		if (active.isDown()) failed.add("a release didn't reach the mapping whose context is active while " + state);

		InputConstants.Key f14 = InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_F14);
		SWITCH.active = false;
		KeyMapping.set(f14, true);
		SWITCH.active = true;
		if (switched.isDown()) failed.add("a press reached a mapping whose context was inactive");
		KeyMapping.set(f14, true);
		if (!switched.isDown()) failed.add("a press didn't reach a mapping whose context is active");
		SWITCH.active = false;
		if (switched.isDown()) failed.add("a mapping whose context is inactive is down");
		KeyMapping.set(f14, false);
		SWITCH.active = true;
		if (switched.isDown()) failed.add("a release didn't reach a mapping whose context was inactive");
		SWITCH.active = false;

		if (KeyMappingContext.conflicts(KeyMappingContext.IN_GAME, KeyMappingContext.IN_SCREEN)) failed.add("IN_GAME conflicts with IN_SCREEN");
		if (!KeyMappingContext.conflicts(KeyMappingContext.ALL, KeyMappingContext.IN_SCREEN)) failed.add("ALL doesn't conflict with IN_SCREEN");
		if (inGame.same(inScreen)) failed.add("the controls screen shows the IN_GAME and IN_SCREEN mappings on one key as a conflict");
		if (KeyMappingContext.of(inScreen) != KeyMappingContext.IN_SCREEN) failed.add("the IN_SCREEN mapping's context is " + KeyMappingContext.of(inScreen));
		if (KeyMappingContext.of(client.options.keyInventory) != KeyMappingContext.ALL) failed.add("the inventory key's conflict context isn't ALL");
		checkScreenInput(client, failed);
	}

	/**
	 * A key pressed and a mouse button clicked in a screen: Forge posts {@code ScreenEvent.KeyPressed.Pre} and
	 * {@code MouseButtonPressed.Pre} before the screen handles them, and Fabricated's listeners give the press to the key
	 * mappings registered with a context whose context is active. The game's input hands a mapping nothing while a screen
	 * is open, so the mapping is down only if the listener put it there. The events are posted for a screen of this
	 * check's own, which no input is handled by: its context (a switch, as the check above) is what the press follows,
	 * whether the game has a screen open or not.
	 */
	private static void checkScreenInput(Minecraft client, List<String> failed) {
		Screen screen = new Screen(Component.empty()) {
		};
		InputConstants.Key key = InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_F15);
		InputConstants.Key button = InputConstants.Type.MOUSE.getOrCreate(MOUSE_BUTTON);
		MouseButtonEvent click = new MouseButtonEvent(0.0, 0.0, new MouseButtonInfo(MOUSE_BUTTON, 0));

		SWITCH.active = true;
		ScreenEvent.KeyPressed.Pre.BUS.post(new ScreenEvent.KeyPressed.Pre(screen, ForgeKeyEvents.press(InputConstants.KEY_F15)));
		if (!screenKey.isDown() || !screenKey.consumeClick()) failed.add("a key pressed in a screen didn't reach a mapping whose context is active");
		ScreenEvent.MouseButtonPressed.Pre.BUS.post(new ScreenEvent.MouseButtonPressed.Pre(screen, 0.0, 0.0, click));
		if (!screenMouse.isDown() || !screenMouse.consumeClick()) failed.add("a mouse button clicked in a screen didn't reach a mapping whose context is active");
		KeyMapping.set(key, false);
		KeyMapping.set(button, false);

		// Pressed while its context is inactive, the mapping is not down once the context is active.
		SWITCH.active = false;
		ScreenEvent.KeyPressed.Pre.BUS.post(new ScreenEvent.KeyPressed.Pre(screen, ForgeKeyEvents.press(InputConstants.KEY_F15)));
		ScreenEvent.MouseButtonPressed.Pre.BUS.post(new ScreenEvent.MouseButtonPressed.Pre(screen, 0.0, 0.0, click));
		SWITCH.active = true;
		if (screenKey.isDown() || screenKey.consumeClick()) failed.add("a key pressed in a screen reached a mapping whose context was inactive");
		if (screenMouse.isDown() || screenMouse.consumeClick()) failed.add("a mouse button clicked in a screen reached a mapping whose context was inactive");
		KeyMapping.set(key, false);
		KeyMapping.set(button, false);

		// The controls screen waiting for the key to give a mapping takes the press as its binding: no mapping gets it.
		KeyBindsScreen capturing = new KeyBindsScreen(screen, client.options);
		capturing.selectedKey = screenKey;
		ScreenEvent.KeyPressed.Pre.BUS.post(new ScreenEvent.KeyPressed.Pre(capturing, ForgeKeyEvents.press(InputConstants.KEY_F15)));
		ScreenEvent.MouseButtonPressed.Pre.BUS.post(new ScreenEvent.MouseButtonPressed.Pre(capturing, 0.0, 0.0, click));
		if (screenKey.isDown() || screenKey.consumeClick()) failed.add("a key pressed while the controls screen waited for a key reached a mapping");
		if (screenMouse.isDown() || screenMouse.consumeClick()) failed.add("a mouse button clicked while the controls screen waited for a key reached a mapping");
		KeyMapping.set(key, false);
		KeyMapping.set(button, false);
		SWITCH.active = false;
	}
}
