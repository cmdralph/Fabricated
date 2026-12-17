package io.github.cmdralph.fabricated.neoforge.particle;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.github.cmdralph.fabricated.neoforge.GameCompat;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.core.MappedRegistry;

/**
 * Hands the providers Fabric mods registered with {@code fabric-particles-v1} to the game's particle provider registry,
 * which is where the game finds each particle type's provider. Upstream's module holds them until the particle resources
 * look the providers up, then registers them (its own mixin there, which the plan leaves out): Fabric keeps the client
 * registries open until then, and NeoForge has frozen them. This opens the registry for that call alone and freezes it
 * again.
 *
 * <p>The module is upstream's code loaded like any Fabric mod, so its classes are looked up by name, and nothing
 * happens when it is not installed.
 */
public final class FabricParticleProviders {
	private static final Logger LOGGER = LoggerFactory.getLogger("Fabricated");
	private static final String REGISTRY = "net.fabricmc.fabric.impl.client.particle.ParticleProviderRegistryImpl";

	private FabricParticleProviders() {
	}

	/** Registers the providers (the call that ends the module's collecting of them), once the particle resources are being made. */
	public static void register() {
		MethodHandle initialize;
		try {
			Class<?> registry = Class.forName(REGISTRY, true, FabricParticleProviders.class.getClassLoader());
			initialize = MethodHandles.publicLookup().findVirtual(registry, "initialize", MethodType.methodType(void.class))
					.bindTo(registry.getField("INSTANCE").get(null));
		} catch (ClassNotFoundException e) {
			return; // fabric-particles-v1 is not installed
		} catch (ReflectiveOperationException | LinkageError e) {
			LOGGER.error("fabric-particles-v1's particle provider registry has an unexpected shape; the particle providers of Fabric mods will not be registered", e);
			return;
		}
		MappedRegistry<?> providers = (MappedRegistry<?>) BuiltInClientRegistries.PARTICLE_PROVIDER;
		GameCompat.unfreeze(providers);
		try {
			initialize.invokeExact();
		} catch (RuntimeException | Error e) {
			throw e;
		} catch (Throwable t) {
			throw new IllegalStateException(t);
		} finally {
			providers.freeze();
		}
	}
}
