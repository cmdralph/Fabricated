package net.minecraft.core.dispenser;

import net.minecraft.core.BlockSource;
import net.minecraft.world.item.ItemStack;

/**
 * Stand-in, never packaged: the game's default dispense behaviour as the test mod's access widener leaves it, its
 * {@code dispense} no longer final, which the test mod compiles against as a Fabric mod compiles against the game its
 * widener opened (CORPUS-130).
 */
public class DefaultDispenseItemBehavior implements DispenseItemBehavior {
	@Override
	public ItemStack dispense(BlockSource source, ItemStack stack) {
		return stack;
	}
}
