package io.github.cmdralph.fabricated.testmod;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** What {@link ItemApiTest} asks NeoForge before 26.4, where an item answers for its equipment slot and its creator mod with the registries. */
final class ItemApiTestCompat {
	private ItemApiTestCompat() {
	}

	/** The slot NeoForge's item hook gives a stack; it doesn't say which entity asks. */
	static EquipmentSlot equipmentSlot(Player player, ItemStack stack) {
		return stack.getEquipmentSlot();
	}

	static String creatorModId(MinecraftServer server, Item item, ItemStack stack) {
		return item.getCreatorModId(server.registryAccess(), stack);
	}
}
