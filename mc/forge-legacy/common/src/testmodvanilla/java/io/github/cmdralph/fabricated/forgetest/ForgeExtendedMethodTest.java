package io.github.cmdralph.fabricated.forgetest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.fabricmc.api.ModInitializer;
import net.minecraft.core.BlockSource;
import net.minecraft.core.dispenser.DefaultDispenseItemBehavior;
import net.minecraft.core.dispenser.DispenseItemBehavior;
import net.minecraft.world.item.ItemStack;

/**
 * A Fabric mod's access widener line making a method extendable by the official name Fabric mods use, which Forge 43
 * and 47 give an SRG name (PLAIN-1): the test mod's makes the game's final
 * {@code DefaultDispenseItemBehavior.dispense} ({@code m_6115_}) extendable, and its class overrides it, as a dispenser
 * behaviour of a Fabric mod does. The line kept the official name, which Forge's class hasn't got, and was left out, so
 * the method stayed final and the class overriding it failed to load (CORPUS-130). The override is called through the
 * game's interface, as a dispenser calls it.
 */
public final class ForgeExtendedMethodTest implements ModInitializer {
	private static final Logger LOGGER = LoggerFactory.getLogger("fabricated_testmod");

	@Override
	public void onInitialize() {
		try {
			Overriding overriding = new Overriding();
			DispenseItemBehavior behavior = overriding;
			behavior.dispense(null, null);
			if (overriding.called) {
				LOGGER.info("FABRICATED-TEST method extended by its official name OK");
			} else {
				LOGGER.error("FABRICATED-TEST method extended by its official name FAILED: the game's method ran, not the override");
			}
		} catch (RuntimeException | LinkageError e) {
			LOGGER.error("FABRICATED-TEST method extended by its official name FAILED", e);
		}
	}

	/** Overrides the game's method the widener made extendable. */
	static final class Overriding extends DefaultDispenseItemBehavior {
		boolean called;

		@Override
		public ItemStack dispense(BlockSource source, ItemStack stack) {
			called = true;
			return stack;
		}
	}
}
