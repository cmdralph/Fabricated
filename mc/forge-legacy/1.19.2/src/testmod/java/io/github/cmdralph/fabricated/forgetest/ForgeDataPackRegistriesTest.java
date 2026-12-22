package io.github.cmdralph.fabricated.forgetest;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * The test mod's part for vanilla's map of the data pack registries a mixin replaced with a copy holding a registry of its
 * own ({@code mixin/RegistryAccessCopyMixin}, as BCLib 2.1's, CORPUS-128): as the server starts, the map holds Forge's own
 * registries, which Forge 43 adds later to the map it keeps, the game's built-in registries hold the mod's with its entry,
 * and the server made its world.
 */
public final class ForgeDataPackRegistriesTest implements ModInitializer {
	/** The mod's own data pack registry ({@code mixin/RegistryAccessCopyMixin}, {@code mixin/BuiltinRegistriesAddMixin}). */
	public static final ResourceKey<Registry<String>> ADDED = ResourceKey.createRegistryKey(new ResourceLocation("fabricated_forgetest", "worldgen/added"));
	/** Another, added by a mixin and a handler of the same names in another package ({@code mixin/twin/RegistryAccessCopyMixin}). */
	public static final ResourceKey<Registry<String>> ADDED_TOO = ResourceKey.createRegistryKey(new ResourceLocation("fabricated_forgetest", "worldgen/added_too"));
	/** The built-in entry of each. */
	public static final ResourceLocation ENTRY = new ResourceLocation("fabricated_forgetest", "entry");

	@Override
	public void onInitialize() {
		ServerLifecycleEvents.SERVER_STARTED.register(server -> ForgeTestMod.run("copied data pack registries", () -> {
			// The game's own registries, which a client makes as it joins a world and a server never does.
			String builtin = RegistryAccess.BUILTIN.get().registryOrThrow(ADDED).get(ENTRY);
			String builtinToo = RegistryAccess.BUILTIN.get().registryOrThrow(ADDED_TOO).get(ENTRY);
			if (!RegistryAccess.REGISTRIES.containsKey(ForgeRegistries.Keys.BIOME_MODIFIERS)) {
				ForgeTestMod.LOGGER.error("FABRICATED-TEST copied data pack registries FAILED: the map has no {}", ForgeRegistries.Keys.BIOME_MODIFIERS);
			} else if (!"a mod's own".equals(builtin) || !"a mod's own".equals(builtinToo)) {
				ForgeTestMod.LOGGER.error("FABRICATED-TEST copied data pack registries FAILED: the built-in registries hold {} and {} as the mod's entries", builtin, builtinToo);
			} else {
				ForgeTestMod.LOGGER.info("FABRICATED-TEST copied data pack registries OK");
			}
		}));
	}
}
