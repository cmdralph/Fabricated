package io.github.cmdralph.fabricated.forgetest;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.RegistryAccess;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * The test mod's part for vanilla's map of the data pack registries a mixin replaced with a copy
 * ({@code mixin/RegistryAccessCopyMixin}, as BCLib 2.1's, CORPUS-128): as the server starts, the map holds Forge's own,
 * which Forge 43 adds later to the map it keeps, and the server made its world.
 */
public final class ForgeDataPackRegistriesTest implements ModInitializer {
	@Override
	public void onInitialize() {
		ServerLifecycleEvents.SERVER_STARTED.register(server -> ForgeTestMod.run("copied data pack registries", () -> {
			if (RegistryAccess.REGISTRIES.containsKey(ForgeRegistries.Keys.BIOME_MODIFIERS)) {
				ForgeTestMod.LOGGER.info("FABRICATED-TEST copied data pack registries OK");
			} else {
				ForgeTestMod.LOGGER.error("FABRICATED-TEST copied data pack registries FAILED: the map has no {}", ForgeRegistries.Keys.BIOME_MODIFIERS);
			}
		}));
	}
}
