package io.github.cmdralph.fabricated.testmod;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import fuzs.forgeconfigapiport.fabric.api.v6.ConfigRegistry;
import fuzs.forgeconfigapiport.fabric.api.v6.ModConfigEvents;
import fuzs.forgeconfigapiport.fabric.fml.config.ModConfig;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * CI test mod part for version 6 of Forge Config API Port's Fabric API (Minecraft 26.4's), which Fabricated's in-game
 * mod provides on NeoForge's own config system, the port's copies of FML's config classes translated to NeoForge's
 * (CFG-6): a local config through the port's registry, by the test mod's Fabric id (whose dashes its NeoForge id
 * doesn't have), with a listener for the port's loading event. The main entrypoint writes the file with values other
 * than the defaults first, which the spec must read right after registering, as with the port; once the server has
 * started NeoForge must have loaded the config once, firing the port's event, and kept the file's values, under the
 * port's file name in the config directory.
 */
public final class ConfigPortTest implements ModInitializer {
	private static final String FILE = TestMod.MOD_ID + "-local.toml";
	private static final AtomicInteger LOADINGS = new AtomicInteger();
	private static ModConfigSpec.BooleanValue enabled;
	private static ModConfigSpec.IntValue count;
	private static volatile ModConfig loaded;
	/** The values right after registering. */
	private static String registered;

	@Override
	public void onInitialize() {
		try {
			Path directory = FabricLoader.getInstance().getConfigDir();
			Files.createDirectories(directory);
			Files.writeString(directory.resolve(FILE), "enabled = false\ncount = 7\n");
			ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
			enabled = builder.define("enabled", true);
			count = builder.defineInRange("count", 3, 0, 10);
			ModConfigSpec spec = builder.build();
			ModConfigEvents.loading(TestMod.MOD_ID).register(config -> {
				if (!FILE.equals(config.getFileName())) return;
				loaded = config;
				LOADINGS.incrementAndGet();
			});
			ConfigRegistry.INSTANCE.register(TestMod.MOD_ID, ModConfig.Type.LOCAL, spec);
			registered = values();
		} catch (IOException | RuntimeException | LinkageError e) {
			TestMod.LOGGER.error("FABRICATED-TEST config port registration failed", e);
			return;
		}
		ServerLifecycleEvents.SERVER_STARTED.register(server -> check());
	}

	private static void check() {
		String now = values();
		ModConfig config = loaded;
		Path file = FabricLoader.getInstance().getConfigDir().resolve(FILE);
		boolean ok = "false/7".equals(registered) && "false/7".equals(now) && LOADINGS.get() == 1 && config != null
				&& config.getType() == ModConfig.Type.LOCAL && config.getLoadedConfig() != null && Files.isRegularFile(file);
		if (ok) {
			TestMod.LOGGER.info("FABRICATED-TEST config port OK");
		} else {
			TestMod.LOGGER.error("FABRICATED-TEST config port FAILED: after registering {}, now {}, loaded {} time(s), config {}, file {}",
					registered, now, LOADINGS.get(), config == null ? "never loaded" : config.getFileName() + " " + config.getType()
					+ (config.getLoadedConfig() == null ? " (not loaded by NeoForge)" : ""), Files.isRegularFile(file) ? file : "missing");
		}
	}

	private static String values() {
		return enabled.get() + "/" + count.get();
	}
}
