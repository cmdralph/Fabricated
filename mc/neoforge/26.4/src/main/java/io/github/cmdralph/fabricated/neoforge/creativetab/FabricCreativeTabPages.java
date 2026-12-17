package io.github.cmdralph.fabricated.neoforge.creativetab;

import net.fabricmc.fabric.api.client.creativetab.v1.FabricCreativeModeInventoryScreen;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.world.item.CreativeModeTab;

/**
 * The creative inventory's tab pages as Fabric's creative tab API lays them out, which NeoForge's page manager shows
 * instead of its own: Fabric gives every tab (a mod's, NeoForge's too) a page, a row and a column, and its screen mixin
 * holds the page the player is on. Without the module NeoForge's own pages stay.
 */
public final class FabricCreativeTabPages {
	/** Fabric's creative tab API is installed. Its classes are only touched then. */
	private static final boolean ENABLED = FabricLoader.getInstance().isModLoaded("fabric-creative-tab-api-v1");

	private FabricCreativeTabPages() {
	}

	/** Whether Fabric's pages replace NeoForge's. */
	public static boolean active() {
		return ENABLED;
	}

	/** The tabs of the page the screen is on, with the tabs every page has, in the order Fabric lays them out. Only when {@link #active()}. */
	public static Iterable<CreativeModeTab> tabs(CreativeModeInventoryScreen screen) {
		FabricCreativeModeInventoryScreen fabric = (FabricCreativeModeInventoryScreen) screen;
		return fabric.getTabsOnPage(fabric.getCurrentPage());
	}

	/** Whether a tab is in the top row, where Fabric put it (it sets the rows and columns of the tabs it pages). */
	public static boolean isTop(CreativeModeTab tab) {
		return tab.row() == CreativeModeTab.Row.TOP;
	}

	/** The column of a tab in its row, where Fabric put it. */
	public static int column(CreativeModeTab tab) {
		return tab.column();
	}
}
