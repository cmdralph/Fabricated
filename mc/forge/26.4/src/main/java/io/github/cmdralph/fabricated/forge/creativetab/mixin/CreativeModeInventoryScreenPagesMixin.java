package io.github.cmdralph.fabricated.forge.creativetab.mixin;

import java.util.ArrayList;
import java.util.List;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.fabricmc.fabric.api.client.creativetab.v1.FabricCreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraftforge.client.gui.CreativeTabsScreenPage;
import net.minecraftforge.common.CreativeModeTabRegistry;

/**
 * Forge 67 builds the creative inventory's tab bars from pages of its own ({@code initForgeCreativeTabs}: ten tabs of
 * Forge's sorted tab list to a page), not from the tab list upstream's hook filters ({@code getVisibleTabs} of Fabric's
 * creative tab API, whose call it left out). Fabricated answers Forge's pages from Fabric's instead: one page, the
 * tabs of Fabric's current page in the rows and columns Fabric gave them (Forge adds its four default tabs to every
 * page), so Fabric's page buttons and keys, and the page and tab selection of {@code FabricCreativeModeInventoryScreen},
 * work as upstream's, over the tabs of Forge's mods too. A page change rebuilds the screen's widgets, which asks this
 * again. Forge's own page buttons and counter appear only beside several pages, so none show.
 */
@Mixin(CreativeModeInventoryScreen.class)
abstract class CreativeModeInventoryScreenPagesMixin {
	@Shadow
	@Final
	private List<CreativeTabsScreenPage> pages;

	@Shadow
	private CreativeTabsScreenPage currentPage;

	@Inject(method = "initForgeCreativeTabs", at = @At("HEAD"), cancellable = true)
	private void fabricated$fabricPage(CallbackInfo ci) {
		FabricCreativeModeInventoryScreen fabric = (FabricCreativeModeInventoryScreen) (Object) this;
		List<CreativeModeTab> tabs = new ArrayList<>(fabric.getTabsOnPage(fabric.getCurrentPage()));
		tabs.removeAll(CreativeModeTabRegistry.getDefaultTabs());
		pages.clear();
		currentPage = new CreativeTabsScreenPage(tabs);
		pages.add(currentPage);
		ci.cancel();
	}
}
