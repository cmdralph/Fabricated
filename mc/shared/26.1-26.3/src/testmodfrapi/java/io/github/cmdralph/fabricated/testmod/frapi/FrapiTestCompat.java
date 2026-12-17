package io.github.cmdralph.fabricated.testmod.frapi;

import org.jspecify.annotations.Nullable;

import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;

/**
 * What the renderer API's test mod does that Minecraft 26.1 to 26.3 and 26.4 ask differently: the HUD element and
 * screen event listeners (26.4's take the graphics only, and the elements have no delta tracker to draw with) and a
 * command's result (26.4's commands have no dispatcher to ask). The checks here take what they need as plain callbacks.
 */
final class FrapiTestCompat {
	private FrapiTestCompat() {
	}

	/** Adds a HUD element drawn after all others; {@code drawn} runs each time it is drawn. */
	static void addLast(Identifier id, Runnable drawn) {
		HudElementRegistry.addLast(id, (graphics, deltaTracker) -> drawn.run());
	}

	/** Attaches a HUD element after the vanilla element {@code vanilla}; {@code drawn} runs each time it is drawn. */
	static void attachAfter(Identifier vanilla, Identifier id, Runnable drawn) {
		HudElementRegistry.attachElementAfter(vanilla, id, (graphics, deltaTracker) -> drawn.run());
	}

	/** Runs {@code drawn} each time the screen has been drawn. */
	static void afterScreenDrawn(Screen screen, Runnable drawn) {
		ScreenEvents.afterExtract(screen).register((shown, graphics, mouseX, mouseY, tickProgress) -> drawn.run());
	}

	/** Runs a command as {@code source}; null if it succeeded, else why it did not. */
	static @Nullable String run(MinecraftServer server, CommandSourceStack source, String command) {
		try {
			return server.getCommands().getDispatcher().execute(command, source.withSuppressedOutput()) == 1 ? null : "result not 1";
		} catch (CommandSyntaxException e) {
			return e.getMessage();
		}
	}
}
