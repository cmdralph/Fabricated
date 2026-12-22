package io.github.cmdralph.fabricated.forgetest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fuzs.forgeconfigapiport.fabric.api.forge.v4.ForgeConfigRegistry;
import io.github.cmdralph.fabricated.testmod.TestMod;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.config.ModConfig;

/**
 * ENTRY-5: a common config registered through Forge Config API Port's API from pre-launch, which Fabricated runs before
 * Forge's mod list holds any container. It registers, reads the file's value right away, as with the port, and by the
 * first server tick ({@link ForgeConfigPortTest#check}) Forge has loaded it.
 */
public final class ForgeEarlyConfigTest implements PreLaunchEntrypoint {
	private static final Logger LOGGER = LoggerFactory.getLogger("Fabricated Test");
	private static final String FILE = TestMod.MOD_ID + "-prelaunch.toml";
	private static ForgeConfigSpec.IntValue count;
	private static ModConfig config;

	@Override
	public void onPreLaunch() {
		try {
			Path directory = FabricLoader.getInstance().getConfigDir();
			Files.createDirectories(directory);
			Files.writeString(directory.resolve(FILE), "count = 7\n");
			ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
			count = builder.defineInRange("count", 3, 0, 10);
			config = ForgeConfigRegistry.INSTANCE.register(TestMod.MOD_ID, ModConfig.Type.COMMON, builder.build(), FILE);
			if (count.get() != 7) LOGGER.error("FABRICATED-TEST pre-launch config FAILED: read {} right after registering", count.get());
		} catch (IOException | RuntimeException | LinkageError e) {
			LOGGER.error("FABRICATED-TEST pre-launch config FAILED", e);
		}
	}

	/** At the first server tick, Forge's config loading done; a registration that failed has said so already. */
	static void check() {
		if (config == null) return;
		if (count.get() == 7 && config.getConfigData() != null && FILE.equals(config.getFileName())) {
			LOGGER.info("FABRICATED-TEST pre-launch config OK");
		} else {
			LOGGER.error("FABRICATED-TEST pre-launch config FAILED: value {}, file {}, loaded by Forge {}", count.get(), config.getFileName(),
					config.getConfigData() != null);
		}
	}
}
