package io.github.cmdralph.fabricated.forge.keymapping;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.fabric.impl.client.keymapping.KeyMappingRegistryImpl;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.listener.Priority;

/**
 * {@code fabric-key-mapping-api-v1} on Forge 66 and 67's client: Fabric mods' key mappings are registered with Forge's
 * key mapping event, where Forge mods register theirs (KEYMAP-3, see {@link KeyMappingRegistryImpl}), and a key or
 * mouse button pressed in a screen reaches the key mappings registered with a context whose context is active, which
 * the game does not do while a screen is open. Upstream does that in listeners of its screen events
 * ({@code ScreenKeyboardEvents.beforeKeyPress}, {@code ScreenMouseEvents.beforeMouseClick}), which need
 * {@code fabric-screen-api-v1}; Forge's events for the same two calls do not: they are posted just before the
 * screen's own, so before every Fabric listener of those events, as upstream's listener is. The controls screen's own
 * key capture is no press, as upstream's. Client only: the class names client classes.
 */
public final class KeyMappingBridge {
	/** The Fabric API module this bridge serves on this version. */
	public static final String MODULE = "fabric-key-mapping-api-v1";

	private KeyMappingBridge() {
	}

	public static void register() {
		RegisterKeyMappingsEvent.BUS.addListener(KeyMappingRegistryImpl::register);
		ScreenEvent.KeyPressed.Pre.BUS.addListener(Priority.HIGHEST, (ScreenEvent.KeyPressed.Pre event) -> {
			if (!capturesKey(event.getScreen())) KeyMappingRegistryImpl.onScreenKey(InputConstants.getKey(event.getInfo()), true);
		});
		ScreenEvent.MouseButtonPressed.Pre.BUS.addListener(Priority.HIGHEST, (ScreenEvent.MouseButtonPressed.Pre event) -> {
			if (!capturesKey(event.getScreen())) KeyMappingRegistryImpl.onScreenKey(InputConstants.Type.MOUSE.getOrCreate(event.getInfo().button()), true);
		});
	}

	/** Whether the screen is the controls screen waiting for the key to give a mapping. */
	private static boolean capturesKey(Object screen) {
		return screen instanceof KeyBindsScreen keyBindsScreen && keyBindsScreen.selectedKey != null;
	}
}
