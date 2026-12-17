package fuzs.forgeconfigapiport.fabric.api.v6;

import fuzs.forgeconfigapiport.fabric.fml.config.ModConfig;
import net.fabricmc.fabric.api.event.Event;

/**
 * Compile-time stand-in for Forge Config API Port's config events, version 6's (Minecraft 26.4's), as a Fabric mod
 * compiles against them; never packaged, and in no game (see {@link ConfigRegistry}).
 */
public final class ModConfigEvents {
	private ModConfigEvents() {
	}

	public static Event<Loading> loading(String modId) {
		throw new UnsupportedOperationException();
	}

	@FunctionalInterface
	public interface Loading {
		void onModConfigLoading(ModConfig modConfig);
	}
}
