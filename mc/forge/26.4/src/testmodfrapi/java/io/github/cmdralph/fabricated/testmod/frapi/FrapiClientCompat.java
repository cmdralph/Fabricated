package io.github.cmdralph.fabricated.testmod.frapi;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.resources.Identifier;

/**
 * What the client half of the renderer and client API test mod asks of the game and of Fabric API where they differ
 * between Minecraft versions: a key press as the game builds it, and a HUD element's draw call. This half is the one
 * for Minecraft 26.4, where a key event says whether it is a repeat and a HUD element is drawn from the graphics alone
 * (its delta tracker comes to its {@code update}).
 */
final class FrapiClientCompat {
	private FrapiClientCompat() {
	}

	/** A first press of the given key, with no modifier. */
	static KeyEvent keyPress(int key) {
		return new KeyEvent(key, 0, 0, false);
	}

	/** Attaches a HUD element before the hotbar that calls the given task each time it is drawn. */
	static void attachBeforeHotbar(Identifier id, Runnable drawn) {
		HudElementRegistry.attachElementBefore(VanillaHudElements.HOTBAR, id, graphics -> drawn.run());
	}
}
