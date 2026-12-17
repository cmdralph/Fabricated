package fuzs.forgeconfigapiport.fabric.api.v6;

import fuzs.forgeconfigapiport.fabric.fml.config.ModConfig;
import net.neoforged.fml.config.IConfigSpec;

/**
 * Compile-time stand-in for Forge Config API Port's registry, version 6's (Minecraft 26.4's), as a Fabric mod compiles
 * against it; never packaged, and in no game: at runtime Fabricated's in-game mod has the interface, typed on NeoForge's
 * classes, and translation points the test mod's references at them.
 */
public interface ConfigRegistry {
	ConfigRegistry INSTANCE = null;

	void register(String modId, ModConfig.Type type, IConfigSpec spec);

	void register(String modId, ModConfig.Type type, IConfigSpec spec, String fileName);
}
