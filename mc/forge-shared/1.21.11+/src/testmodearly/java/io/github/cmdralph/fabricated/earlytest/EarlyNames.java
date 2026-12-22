package io.github.cmdralph.fabricated.earlytest;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraftforge.event.server.ServerStartedEvent;

/** 1.21.11 and later's names for what EarlyContentTest asks (a block's and an item's properties name their id), and their Forge's event. */
final class EarlyNames {
	static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath("fabricated-testmod-early", path);
	}

	static BlockBehaviour.Properties block(Identifier id) {
		return BlockBehaviour.Properties.of().setId(ResourceKey.create(Registries.BLOCK, id));
	}

	static Item.Properties item(Identifier id) {
		return new Item.Properties().setId(ResourceKey.create(Registries.ITEM, id));
	}

	/** Forge's event, as this mod has no Fabric API to ask. */
	static void onServerStarted(Runnable task) {
		ServerStartedEvent.BUS.addListener(event -> task.run());
	}
}
