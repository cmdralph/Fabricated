package fuzs.forgeconfigapiport.fabric.fml.config;

import java.nio.file.Path;

import net.neoforged.fml.config.IConfigSpec;

/**
 * Compile-time stand-in for Forge Config API Port's copy of FML's config class, version 6's (Minecraft 26.4's); never
 * packaged, and in no game: translation points the test mod's references at NeoForge's class, which the in-game mod's
 * API for the port is typed on.
 */
public final class ModConfig {
	private ModConfig() {
	}

	public Type getType() {
		throw new UnsupportedOperationException();
	}

	public String getFileName() {
		throw new UnsupportedOperationException();
	}

	public IConfigSpec getSpec() {
		throw new UnsupportedOperationException();
	}

	public String getModId() {
		throw new UnsupportedOperationException();
	}

	public IConfigSpec.ILoadedConfig getLoadedConfig() {
		throw new UnsupportedOperationException();
	}

	public Path getFullPath() {
		throw new UnsupportedOperationException();
	}

	public enum Type {
		LOCAL, CLIENT, SYNCED, STARTUP;

		public String extension() {
			throw new UnsupportedOperationException();
		}
	}
}
