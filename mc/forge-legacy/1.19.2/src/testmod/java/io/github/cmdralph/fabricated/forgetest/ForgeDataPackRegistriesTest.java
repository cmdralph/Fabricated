package io.github.cmdralph.fabricated.forgetest;

import com.mojang.serialization.Codec;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * The test mod's part for vanilla's map of the data pack registries a mixin replaced with a copy holding one more
 * ({@code mixin/RegistryAccessCopyMixin}, as BCLib 2.1's, CORPUS-128): as the server starts, the map holds the copy's
 * registry and Forge's own, which Forge 43 adds later to the map it keeps, and the server made its world.
 */
public final class ForgeDataPackRegistriesTest implements ModInitializer {
	/** The registry the copy adds. */
	public static final ResourceKey<Registry<String>> COPIED = ResourceKey.createRegistryKey(new ResourceLocation(ForgeTestMod.NAMESPACE, "copied_registry"));

	/** The copy's registry, of strings, sent to no client. */
	public static RegistryAccess.RegistryData<String> copied() {
		return new RegistryAccess.RegistryData<>(COPIED, Codec.STRING, null);
	}

	@Override
	public void onInitialize() {
		ServerLifecycleEvents.SERVER_STARTED.register(server -> ForgeTestMod.run("copied data pack registries", () -> {
			boolean copied = RegistryAccess.knownRegistries().anyMatch(data -> data.key().equals(COPIED));
			boolean forges = RegistryAccess.knownRegistries().anyMatch(data -> data.key().equals(ForgeRegistries.Keys.BIOME_MODIFIERS));
			if (copied && forges) {
				ForgeTestMod.LOGGER.info("FABRICATED-TEST copied data pack registries OK");
			} else {
				ForgeTestMod.LOGGER.error("FABRICATED-TEST copied data pack registries FAILED: the copy's registry {}, Forge's biome modifiers {}", copied, forges);
			}
		}));
	}
}
