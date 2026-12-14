package io.github.cmdralph.fabricated.testmod.frapi;

import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;

/**
 * What the renderer API's test mod does that Minecraft 26.1 to 26.3 and 26.4 ask differently: the HUD element and
 * screen event listeners (26.4's take the graphics only, and the elements have no delta tracker to draw with) and a
 * command's result (26.4's commands have no dispatcher to ask: the command runs through the game's own entry for a
 * command line, and its success is read from what it tells its source). The checks here take what they need as plain
 * callbacks.
 */
final class FrapiTestCompat {
	private FrapiTestCompat() {
	}

	/** Adds a HUD element drawn after all others; {@code drawn} runs each time it is drawn. */
	static void addLast(Identifier id, Runnable drawn) {
		HudElementRegistry.addLast(id, graphics -> drawn.run());
	}

	/** Attaches a HUD element after the vanilla element {@code vanilla}; {@code drawn} runs each time it is drawn. */
	static void attachAfter(Identifier vanilla, Identifier id, Runnable drawn) {
		HudElementRegistry.attachElementAfter(vanilla, id, graphics -> drawn.run());
	}

	/** Runs {@code drawn} each time the screen has been drawn. */
	static void afterScreenDrawn(Screen screen, Runnable drawn) {
		ScreenEvents.afterExtract(screen).register((shown, graphics) -> drawn.run());
	}

	/**
	 * Runs a command as {@code source}; null if it succeeded, else why it did not. A command that does what it should
	 * tells its source with a message of its own ({@code commands.summon.success} for summoning): that message is what
	 * tells it from the failures, which are told with the command's error text.
	 */
	static @Nullable String run(MinecraftServer server, CommandSourceStack source, String command) {
		List<Component> told = new ArrayList<>();
		CommandSourceStack recording = source.withSource(new CommandSource() {
			@Override
			public void sendSystemMessage(Component message) {
				told.add(message);
			}

			@Override
			public boolean acceptsSuccess() {
				return true;
			}

			@Override
			public boolean acceptsFailure() {
				return true;
			}

			@Override
			public boolean shouldInformAdmins() {
				return false;
			}
		});
		server.getCommands().performPrefixedCommand(recording, command);
		boolean succeeded = told.stream().anyMatch(message -> message.getContents() instanceof TranslatableContents translatable
				&& translatable.getKey().equals("commands.summon.success"));
		return succeeded ? null : "told " + told.stream().map(Component::getString).toList();
	}
}
