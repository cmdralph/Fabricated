package io.github.cmdralph.fabricated.testmod;

import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.world.inventory.MenuType;

/** Registers a menu's screen with vanilla's method the test mod's access widener opens, as Minecraft 26.3 and before have it. */
final class MenuScreenTestCompat {
	private MenuScreenTestCompat() {
	}

	static void register(MenuType<?> type, MenuScreens.ScreenConstructor<?, ?> screen) throws ReflectiveOperationException {
		MenuScreens.class.getMethod("register", MenuType.class, MenuScreens.ScreenConstructor.class).invoke(null, type, screen);
	}
}
