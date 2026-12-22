package io.github.cmdralph.fabricated.forgetest;

import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.crafting.Ingredient;
import net.fabricmc.fabric.api.registry.FabricBrewingRecipeRegistryBuilder;

/**
 * The Forge 52 test mod's part for fabric-content-registries-v0's brewing recipes (CI-8; with Fabric API's jar only):
 * an awkward potion brewed with the test item, through a recipe registered in
 * {@code FabricBrewingRecipeRegistryBuilder.BUILD}, must give a potion of luck. Upstream runs the event as vanilla's
 * builder of the brewing recipes is built, which Forge 52 patches, and Forge 52 brews through a list of recipes of its
 * own, vanilla's first: the server's brewing recipes are asked for the result as the brewing stand asks them
 * ({@code mix}).
 */
public final class ForgeBrewingTest {
	private ForgeBrewingTest() {
	}

	/** From the main entrypoint, once the test item is registered; only with Fabric API's content registries module. */
	static void register() {
		FabricBrewingRecipeRegistryBuilder.BUILD.register(builder -> ((FabricBrewingRecipeRegistryBuilder) builder)
				.registerPotionRecipe(Potions.AWKWARD, Ingredient.of(ForgeTestMod.testItem), Potions.LUCK));
	}

	/** At the first server tick. */
	public static void check(MinecraftServer server) {
		ItemStack awkward = PotionContents.createItemStack(Items.POTION, Potions.AWKWARD);
		ItemStack brewed = server.potionBrewing().mix(new ItemStack(ForgeTestMod.testItem), awkward);
		PotionContents contents = brewed.getOrDefault(DataComponents.POTION_CONTENTS, PotionContents.EMPTY);
		if (contents.is(Potions.LUCK)) {
			ForgeTestMod.LOGGER.info("FABRICATED-TEST brewing recipe OK");
		} else {
			ForgeTestMod.LOGGER.error("FABRICATED-TEST brewing recipe FAILED: an awkward potion brewed with the test item gave {}", contents);
		}
	}
}
