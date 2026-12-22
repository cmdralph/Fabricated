package io.github.cmdralph.fabricated.loader;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/** The warnings for the player that reach the in-game mod's sink (loader/forge-shared, on every Forge line). */
class ForgeLoaderHooksTest {
	/**
	 * ENTRY-5: the pre-launch entrypoints run before the in-game mod is constructed, so what is raised there (Essential's
	 * download, which loads from the next launch) is held until the mod says where warnings go.
	 */
	@Test
	void holdsWarningsUntilTheInGameModShowsThem() {
		ForgeLoaderHooks.warn("first");
		ForgeLoaderHooks.warn("second");
		List<String> shown = new ArrayList<>();
		ForgeLoaderHooks.warnings(shown::add);
		assertEquals(List.of("first", "second"), shown);
		ForgeLoaderHooks.warn("third");
		assertEquals(List.of("first", "second", "third"), shown);
		// Shown once: a later sink gets only what comes after.
		List<String> later = new ArrayList<>();
		ForgeLoaderHooks.warnings(later::add);
		ForgeLoaderHooks.warn("fourth");
		assertEquals(List.of("fourth"), later);
	}
}
