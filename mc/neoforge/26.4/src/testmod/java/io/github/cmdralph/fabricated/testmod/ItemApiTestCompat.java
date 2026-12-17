package io.github.cmdralph.fabricated.testmod;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** What {@link ItemApiTest} asks the game on 26.4, where an entity decides an item's equipment slot and an item names its creator mod from the stack alone. */
final class ItemApiTestCompat {
	private ItemApiTestCompat() {
	}

	/** The slot the entity puts the stack in, as vanilla asks it. */
	static EquipmentSlot equipmentSlot(Player player, ItemStack stack) {
		return player.getEquipmentSlotForItem(stack);
	}

	static String creatorModId(MinecraftServer server, Item item, ItemStack stack) {
		return item.getCreatorModId(stack);
	}
}
