package io.github.cmdralph.fabricated.neoforge.keymapping;

import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingContext;
import net.fabricmc.fabric.impl.client.keymapping.KeyMappingExtensions;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

/**
 * Whether a key mapping may take a key's press in the game's current state, by the context Fabric's key mapping API gave
 * it. Without that module every mapping may, and so it does with a release of the module that has no contexts yet:
 * Fabric API for 26.3 got them after its release 0.164.
 */
public final class KeyMappingContexts {
	/** Fabric's key mapping API is installed, in a release with contexts. Its classes are only touched then. */
	private static final boolean ENABLED = FabricLoader.getInstance().isModLoaded("fabric-key-mapping-api-v1") && hasContexts();

	private KeyMappingContexts() {
	}

	/** False for a mapping whose Fabric context is not active now: a mapping without one is always active. */
	public static boolean active(KeyMapping mapping) {
		return !ENABLED || Fabric.active(mapping);
	}

	/** Whether the module has the classes that give a mapping its context: only its newer releases do. */
	private static boolean hasContexts() {
		try {
			Class.forName("net.fabricmc.fabric.impl.client.keymapping.KeyMappingExtensions", false, KeyMappingContexts.class.getClassLoader());
			Class.forName("net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingContext", false, KeyMappingContexts.class.getClassLoader());
			return true;
		} catch (ClassNotFoundException e) {
			return false;
		}
	}

	/** Everything that names Fabric's key mapping API: loaded only once {@link #ENABLED} is known to be true. */
	private static final class Fabric {
		static boolean active(KeyMapping mapping) {
			if (!(mapping instanceof KeyMappingExtensions extensions)) return true;
			KeyMappingContext context = extensions.fabric_getContext();
			return context == null || context.isActive(Minecraft.getInstance());
		}
	}
}
