package io.github.cmdralph.fabricated.testmod;

import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Predicate;

import com.mojang.brigadier.CommandDispatcher;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.CreativeModeTabRegistry;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.registries.RegistryBuilder;

/**
 * What the test mod's shared checks (mc/shared) ask of the platform they run on, NeoForge here. Every platform's test mod
 * has this class with these methods, so the checks compile against each platform's.
 */
final class TestPlatform {
	/**
	 * Whether the early registry writes ({@link TestMod#earlyRegistryWrites}) also build and register a block and an item
	 * (REG-15). Forge 43 and 47 leave it out: their half isn't shown to hold them yet.
	 */
	static final boolean EARLY_CONTENT = true;

	/**
	 * Whether a payload over its type's size ({@code registerLarge}) is refused however it arrives (NET-17): yes, as
	 * Fabricated's own networking module checks every payload it decodes. Fabric API's checks those it joins from parts.
	 */
	static final boolean REFUSES_WHOLE_OVER_SIZE = true;

	private TestPlatform() {
	}

	/** Whether the platform loaded a mod of its own with this id (Forgified Fabric API's modules, ci/neoforge/standins.py's). */
	static boolean isModLoaded(String modId) {
		return ModList.get().isLoaded(modId);
	}

	/** The creative tabs in the order the platform shows them. */
	static List<CreativeModeTab> sortedCreativeTabs() {
		return CreativeModeTabRegistry.getSortedCreativeModeTabs();
	}

	/** Client only: whether the platform's mod list has a config screen for the mod. */
	static boolean hasConfigScreen(String modId) {
		return ModList.get().getModContainerById(modId).flatMap(c -> c.getCustomExtension(IConfigScreenFactory.class)).isPresent();
	}

	/** Makes a registry the platform tracks, as a mod of the platform's makes one, without adding it to the root registry. */
	static <T> void createTrackedRegistry(ResourceKey<Registry<T>> key) {
		new RegistryBuilder<>(key).create();
	}

	/** Whether a left click starting to break a block, as the platform's hook fires it, was cancelled. */
	static boolean leftClickBlockCancelled(Player player, BlockPos pos) {
		return CommonHooks.onLeftClickBlock(player, pos, Direction.UP, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK).isCanceled();
	}

	/** Registers server commands each time the platform builds the command tree. */
	static void registerCommands(Consumer<CommandDispatcher<CommandSourceStack>> commands) {
		NeoForge.EVENT_BUS.addListener(RegisterCommandsEvent.class, event -> commands.accept(event.getDispatcher()));
	}

	/** Whether the platform takes the player for a fake one. */
	static boolean isFakePlayer(Player player) {
		return player.isFakePlayer();
	}

	/** Whether the registry's entries are synced to clients. */
	static boolean syncs(Registry<?> registry) {
		return registry.doesSync();
	}

	/** The id an id names in the registry, an alias resolved. */
	static <T> Identifier resolve(Registry<T> registry, Identifier id) {
		return registry.resolve(id);
	}

	/**
	 * A block overriding the platform's extensions for a player's break (SEAM-3) and harvest check (SEAM-4): it leaves
	 * amethyst, and answers its harvest check itself ({@link BreakOverride}).
	 */
	static Block breakOverride(BlockBehaviour.Properties properties) {
		return new BreakOverride(properties);
	}

	/** Lets players harvest the blocks {@code granted} accepts, as a mod of the platform's does through its harvest check event. */
	static void grantHarvest(Predicate<BlockState> granted) {
		NeoForge.EVENT_BUS.addListener(PlayerEvent.HarvestCheck.class, event -> {
			if (granted.test(event.getTargetBlock())) event.setCanHarvest(true);
		});
	}

	/** A player to send chat as: the platform's own fake player, which takes part in chat as any player does. */
	static ServerPlayer chatPlayer(ServerLevel level) {
		return FakePlayerFactory.getMinecraft(level);
	}

	/**
	 * The player's ordinary chat message as the platform's chat handling decorates it (CHAT-1): the decorator it asks for
	 * where vanilla asks the server's, with the message the player sent. Null where the platform's chat event was cancelled,
	 * which drops the message.
	 */
	static Component decorateChat(ServerPlayer player, Component message) {
		return CommonHooks.getServerChatSubmittedDecorator().decorate(player, message);
	}

	/**
	 * Listens to the platform's chat event for ordinary chat: the handler gets the player and the message and answers the
	 * message the platform goes on with, or null to cancel the event.
	 */
	static void onChat(BiFunction<ServerPlayer, Component, Component> handler) {
		NeoForge.EVENT_BUS.addListener(ServerChatEvent.class, event -> {
			Component message = handler.apply(event.getPlayer(), event.getMessage());
			if (message == null) {
				event.setCanceled(true);
			} else {
				event.setMessage(message);
			}
		});
	}
}
