package io.github.cmdralph.fabricated.earlytest;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartedEvent;

/** Minecraft 1.21.1's names for what EarlyContentTest asks (its blocks and items don't name their ids), and Forge 52's event. */
final class EarlyNames {
	static ResourceLocation id(String path) {
		return ResourceLocation.fromNamespaceAndPath("fabricated-testmod-early", path);
	}

	static BlockBehaviour.Properties block(ResourceLocation id) {
		return BlockBehaviour.Properties.of();
	}

	static Item.Properties item(ResourceLocation id) {
		return new Item.Properties();
	}

	/** Forge's event, as this mod has no Fabric API to ask. */
	static void onServerStarted(Runnable task) {
		MinecraftForge.EVENT_BUS.addListener((ServerStartedEvent event) -> task.run());
	}
}
