package io.github.cmdralph.fabricated.testmod;

import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.core.WritableRegistry;
import net.minecraft.world.inventory.MenuType;

/**
 * Registers a menu's screen with vanilla's method the test mod's access widener opens, as Fabric mods do from Minecraft
 * 26.4: the screens are a client registry there, which a client entrypoint finds open.
 */
final class MenuScreenTestCompat {
	private MenuScreenTestCompat() {
	}

	static void register(MenuType<?> type, MenuScreens.ScreenConstructor<?, ?> screen) throws ReflectiveOperationException {
		MenuScreens.class.getMethod("register", WritableRegistry.class, MenuType.class, MenuScreens.ScreenConstructor.class)
				.invoke(null, BuiltInClientRegistries.MENU_SCREEN, type, screen);
	}
}
