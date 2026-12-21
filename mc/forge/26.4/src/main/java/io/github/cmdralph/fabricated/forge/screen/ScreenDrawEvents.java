package io.github.cmdralph.fabricated.forge.screen;

import org.jspecify.annotations.Nullable;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.screens.Screen;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.listener.Priority;

/**
 * Fabric API's {@code ScreenEvents.beforeExtract} and {@code afterExtract} ({@code fabric-screen-api-v1}, passed
 * through) on Forge 67, from Forge's {@link ScreenEvent.Render} events, which Forge posts around the screen's
 * drawing where upstream's wrapper sat: Forge's GUI no longer calls the screen itself but through its own hook, so the
 * plan leaves upstream's wrapper out. Fabric's events run right around the screen: after Forge mods' {@code Pre}
 * listeners (and only when none cancelled the drawing), before their {@code Post} listeners. Forge posts {@code Post}
 * even for a drawing a {@code Pre} listener cancelled, where upstream's two events always come as a pair, so
 * {@code afterExtract} only follows a {@code beforeExtract} that ran. Upstream's callbacks take the screen and its
 * graphics only on 26.4: the mouse position and the frame's tick are read from the graphics.
 */
public final class ScreenDrawEvents {
	private ScreenDrawEvents() {
	}

	/** Called once on the client; nothing is registered without Fabric API's screen module. */
	public static void register() {
		if (FabricLoader.getInstance().isModLoaded("fabric-screen-api-v1")) Upstream.register();
	}

	/** Everything that names Fabric's screen module: loaded only once it is known to be installed. */
	private static final class Upstream {
		/**
		 * The screen whose {@code beforeExtract} ran and whose {@code afterExtract} has not: Forge draws its screens one
		 * after the other (a layer's {@code Pre}, drawing and {@code Post} before the next layer's), all on the render thread.
		 */
		private static @Nullable Screen begun;

		private Upstream() {
		}

		static void register() {
			ScreenEvent.Render.Pre.BUS.addListener(Priority.LOWEST, (ScreenEvent.Render.Pre event) -> {
				ScreenEvents.beforeExtract(event.getScreen()).invoker().beforeExtract(event.getScreen(), event.getGuiGraphics());
				begun = event.getScreen();
			});
			ScreenEvent.Render.Post.BUS.addListener(Priority.HIGHEST, (ScreenEvent.Render.Post event) -> {
				if (begun != event.getScreen()) return;
				begun = null;
				ScreenEvents.afterExtract(event.getScreen()).invoker().afterExtract(event.getScreen(), event.getGuiGraphics());
			});
		}
	}
}
