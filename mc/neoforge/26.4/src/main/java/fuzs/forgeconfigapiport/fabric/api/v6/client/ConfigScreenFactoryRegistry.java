package fuzs.forgeconfigapiport.fabric.api.v6.client;

import java.util.function.BiFunction;

import io.github.cmdralph.fabricated.neoforge.config.ForgeConfigApiPortScreens;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.client.gui.screens.Screen;

/**
 * Version 6 of Forge Config API Port's config screens: behind the config button of NeoForge's mod list. Client only.
 * The screen of {@link #register(String)} is NeoForge's own {@code ConfigurationScreen}, which a Fabric mod's references
 * to the port's copy are translated to.
 */
public interface ConfigScreenFactoryRegistry {
	ConfigScreenFactoryRegistry INSTANCE = new ConfigScreenFactoryRegistry() {
		@Override
		public void register(String modId) {
			ForgeConfigApiPortScreens.register(modId);
		}

		@Override
		public void register(String modId, BiFunction<ModContainer, Screen, Screen> factory) {
			ForgeConfigApiPortScreens.registerWithContainer(modId, factory);
		}
	};

	void register(String modId);

	void register(String modId, BiFunction<ModContainer, Screen, Screen> factory);
}
