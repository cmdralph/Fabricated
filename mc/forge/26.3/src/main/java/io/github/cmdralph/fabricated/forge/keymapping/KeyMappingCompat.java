package io.github.cmdralph.fabricated.forge.keymapping;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Options;

/**
 * What the shared key mapping mixins ask the game's options for that Minecraft 26.3 names its own way: the key mapping
 * that opens the list of the other players on the server.
 */
public final class KeyMappingCompat {
	private KeyMappingCompat() {
	}

	public static KeyMapping otherPlayersKey(Options options) {
		return options.keySocialInteractions;
	}
}
