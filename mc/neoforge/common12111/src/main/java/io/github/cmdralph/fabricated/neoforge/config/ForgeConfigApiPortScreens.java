package io.github.cmdralph.fabricated.neoforge.config;

import java.util.function.BiFunction;

import com.mojang.datafixers.util.Function4;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

/** Forge Config API Port's config screens, behind the config button of NeoForge's mod list. Client only. */
public final class ForgeConfigApiPortScreens {
	private ForgeConfigApiPortScreens() {
	}

	/*
	 * NeoForge's config screen for the port's constructors, which take the mod's id where NeoForge's take its container.
	 * Translation points a Fabric mod's constructor references (ConfigurationScreen::new, typically the factory it
	 * registers below) at these.
	 */

	public static ConfigurationScreen configurationScreen(String modId, Screen parent) {
		return new ConfigurationScreen(ForgeConfigApiPortBridge.modContainer(modId), parent);
	}

	public static ConfigurationScreen configurationScreen(String modId, Screen parent, ConfigurationScreen.ConfigurationSectionScreen.Filter filter) {
		return new ConfigurationScreen(ForgeConfigApiPortBridge.modContainer(modId), parent, filter);
	}

	public static ConfigurationScreen configurationScreen(String modId, Screen parent,
			Function4<ConfigurationScreen, ModConfig.Type, ModConfig, Component, Screen> sectionScreen) {
		return new ConfigurationScreen(ForgeConfigApiPortBridge.modContainer(modId), parent, sectionScreen);
	}

	/*
	 * The same for version 6 of the port's constructors (Minecraft 26.4's), which take the Fabric mod's Fabric container.
	 */

	public static ConfigurationScreen configurationScreen(net.fabricmc.loader.api.ModContainer container, Screen parent) {
		return new ConfigurationScreen(ForgeConfigApiPortBridge.modContainer(container), parent);
	}

	public static ConfigurationScreen configurationScreen(net.fabricmc.loader.api.ModContainer container, Screen parent,
			ConfigurationScreen.ConfigurationSectionScreen.Filter filter) {
		return new ConfigurationScreen(ForgeConfigApiPortBridge.modContainer(container), parent, filter);
	}

	public static ConfigurationScreen configurationScreen(net.fabricmc.loader.api.ModContainer container, Screen parent,
			Function4<ConfigurationScreen, ModConfig.Type, ModConfig, Component, Screen> sectionScreen) {
		return new ConfigurationScreen(ForgeConfigApiPortBridge.modContainer(container), parent, sectionScreen);
	}

	/** The port's config screen for a mod, unless the mod registered one with NeoForge itself. */
	public static void register(String modId, BiFunction<String, Screen, Screen> factory) {
		registerExtension(modId, (container, parent) -> factory.apply(modId, parent));
	}

	/** Version 6's: NeoForge's own config screen for a mod, unless the mod registered one with NeoForge itself. */
	public static void register(String modId) {
		registerExtension(modId, ConfigurationScreen::new);
	}

	/** Version 6's: the mod's screen, made from its Fabric container, unless the mod registered one with NeoForge itself. */
	public static void registerWithContainer(String modId, BiFunction<net.fabricmc.loader.api.ModContainer, Screen, Screen> factory) {
		net.fabricmc.loader.api.ModContainer fabric = FabricLoader.getInstance().getModContainer(modId).orElseThrow();
		registerExtension(modId, (container, parent) -> factory.apply(fabric, parent));
	}

	private static void registerExtension(String modId, BiFunction<ModContainer, Screen, Screen> factory) {
		ForgeConfigApiPortBridge.container(modId).ifPresent(container -> {
			if (container.getCustomExtension(IConfigScreenFactory.class).isEmpty()) {
				container.registerExtensionPoint(IConfigScreenFactory.class, factory::apply);
			}
		});
	}
}
