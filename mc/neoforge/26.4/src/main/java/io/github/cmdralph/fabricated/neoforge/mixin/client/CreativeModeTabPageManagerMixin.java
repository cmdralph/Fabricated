package io.github.cmdralph.fabricated.neoforge.mixin.client;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import io.github.cmdralph.fabricated.neoforge.creativetab.FabricCreativeTabPages;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.world.item.CreativeModeTab;
import net.neoforged.neoforge.client.gui.CreativeModeTabPageManager;

/**
 * Answers NeoForge's creative tab page manager from Fabric's pages when the creative tab API is there. Fabric's screen
 * mixin keeps the page the player is on, pages with its own buttons and keys, and cancels the selection of a tab not on
 * that page, so the tabs the screen builds have to be that page's (at the places Fabric gave them): left to
 * NeoForge's pages, tabs of Fabric's current page would not be built, or two pages' tabs would be, and the tab selection
 * would fail. NeoForge's own page buttons and page counter go, as Fabric's take their place. Fabric's pages hold every
 * registered tab, NeoForge's mods' as well.
 */
@Mixin(CreativeModeTabPageManager.class)
abstract class CreativeModeTabPageManagerMixin {
	@Shadow
	@Final
	private CreativeModeInventoryScreen owner;

	@Inject(method = "hasMultiplePages", at = @At("HEAD"), cancellable = true)
	private void fabricated$noOwnPages(CallbackInfoReturnable<Boolean> cir) {
		if (FabricCreativeTabPages.active()) cir.setReturnValue(false);
	}

	@Inject(method = "getCurrentTabs", at = @At("HEAD"), cancellable = true)
	private void fabricated$fabricPage(CallbackInfoReturnable<Iterable<CreativeModeTab>> cir) {
		if (FabricCreativeTabPages.active()) cir.setReturnValue(FabricCreativeTabPages.tabs(owner));
	}

	@Inject(method = "isTop", at = @At("HEAD"), cancellable = true)
	private void fabricated$fabricRow(CreativeModeTab tab, CallbackInfoReturnable<Boolean> cir) {
		if (FabricCreativeTabPages.active()) cir.setReturnValue(FabricCreativeTabPages.isTop(tab));
	}

	@Inject(method = "getColumn", at = @At("HEAD"), cancellable = true)
	private void fabricated$fabricColumn(CreativeModeTab tab, CallbackInfoReturnable<Integer> cir) {
		if (FabricCreativeTabPages.active()) cir.setReturnValue(FabricCreativeTabPages.column(tab));
	}
}
