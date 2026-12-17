package fuzs.forgeconfigapiport.fabric.api.v6;

import io.github.cmdralph.fabricated.neoforge.config.ForgeConfigApiPortBridge;
import net.neoforged.fml.config.IConfigSpec;
import net.neoforged.fml.config.ModConfig;

/**
 * Version 6 of Forge Config API Port's Fabric registry (Minecraft 26.4's), provided by Fabricated on NeoForge's own
 * config system, whose classes a Fabric mod's references to the port's copies are translated to. Configs are
 * registered with the Fabric mod's NeoForge container, under the file names the port uses. The port's overloads taking
 * Forge's {@code IConfigSpec} aren't provided: NeoForge has no such class.
 */
public interface ConfigRegistry {
	ConfigRegistry INSTANCE = new ConfigRegistry() {
		@Override
		public void register(String modId, ModConfig.Type type, IConfigSpec spec) {
			ForgeConfigApiPortBridge.register(modId, type, spec, ForgeConfigApiPortBridge.defaultFileName(modId, type));
		}

		@Override
		public void register(String modId, ModConfig.Type type, IConfigSpec spec, String fileName) {
			ForgeConfigApiPortBridge.register(modId, type, spec, fileName);
		}
	};

	void register(String modId, ModConfig.Type type, IConfigSpec spec);

	void register(String modId, ModConfig.Type type, IConfigSpec spec, String fileName);
}
