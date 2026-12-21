package io.github.cmdralph.fabricated.forgetest;

import net.minecraft.client.input.KeyEvent;

/**
 * The key events the key mapping check posts to Forge's screen events, as Minecraft 26.4 builds them: with the flag that
 * says whether the press is a repeat (26.3's half has none).
 */
final class ForgeKeyEvents {
	private ForgeKeyEvents() {
	}

	/** A first press of the given key, with no modifier. */
	static KeyEvent press(int key) {
		return new KeyEvent(key, 0, 0, false);
	}
}
