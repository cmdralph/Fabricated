package io.github.cmdralph.fabricated.neoforge.rendering;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.fabricmc.fabric.api.event.Event;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Fires {@code fabric-screen-api-v1}'s {@code ScreenEvents.beforeExtract}/{@code afterExtract} ({@code beforeRender}/{@code
 * afterRender} on 1.21.11, which draw with {@code GuiGraphics}) from NeoForge's
 * {@link ScreenEvent.Render} events, which NeoForge posts around the same call upstream's mixin wraps (that mixin
 * handler is left out by the Fabric API plan; the rest of the module is upstream's code).
 *
 * <p>The module is loaded like any Fabric mod, so its classes are looked up by name, and nothing is registered when
 * it is not installed.
 */
public final class ScreenRenderBridge {
	private static final Logger LOGGER = LoggerFactory.getLogger("Fabricated");
	private static final String EVENTS = "net.fabricmc.fabric.api.client.screen.v1.ScreenEvents";

	private final MethodHandle beforeEvent;
	private final MethodHandle before;
	private final MethodHandle afterEvent;
	private final MethodHandle after;
	/**
	 * The screen whose first event ran and whose second has not: NeoForge draws its screens one after the other (a layer's
	 * {@code Pre}, drawing and {@code Post} before the next layer's), all on the render thread.
	 */
	private @Nullable Screen begun;

	private ScreenRenderBridge(MethodHandle beforeEvent, MethodHandle before, MethodHandle afterEvent, MethodHandle after) {
		this.beforeEvent = beforeEvent;
		this.before = before;
		this.afterEvent = afterEvent;
		this.after = after;
	}

	public static void register() {
		ClassLoader loader = ScreenRenderBridge.class.getClassLoader();
		Class<?> events;
		try {
			events = Class.forName(EVENTS, false, loader);
		} catch (ClassNotFoundException e) {
			return; // fabric-screen-api-v1 is not installed
		}
		ScreenRenderBridge bridge;
		try {
			MethodHandles.Lookup lookup = MethodHandles.publicLookup();
			String stage = hasClass(EVENTS + "$BeforeExtract", loader) ? "Extract" : "Render";
			Class<?> graphics = ScreenEvent.Render.class.getMethod("getGuiGraphics").getReturnType();
			MethodType call = MethodType.methodType(void.class, Screen.class, graphics, int.class, int.class, float.class);
			MethodType erased = call.changeParameterType(1, Object.class).insertParameterTypes(0, Object.class);
			bridge = new ScreenRenderBridge(
					lookup.findStatic(events, "before" + stage, MethodType.methodType(Event.class, Screen.class)),
					lookup.findVirtual(Class.forName(EVENTS + "$Before" + stage, false, loader), "before" + stage, call).asType(erased),
					lookup.findStatic(events, "after" + stage, MethodType.methodType(Event.class, Screen.class)),
					lookup.findVirtual(Class.forName(EVENTS + "$After" + stage, false, loader), "after" + stage, call).asType(erased));
		} catch (ReflectiveOperationException | LinkageError e) {
			LOGGER.error("fabric-screen-api-v1's ScreenEvents has an unexpected shape; its drawing events will not fire", e);
			return;
		}
		// Fabric's events run right around the screen: after NeoForge mods' Pre listeners (and only when none cancelled
		// the rendering), before their Post listeners. NeoForge posts Post even for a rendering a Pre listener cancelled,
		// where upstream's two events always come as a pair, so the second only follows a first that ran.
		NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, ScreenEvent.Render.Pre.class, event -> {
			bridge.fire(bridge.beforeEvent, bridge.before, event);
			bridge.begun = event.getScreen();
		});
		NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, ScreenEvent.Render.Post.class, event -> {
			if (bridge.begun != event.getScreen()) return;
			bridge.begun = null;
			bridge.fire(bridge.afterEvent, bridge.after, event);
		});
	}

	private static boolean hasClass(String name, ClassLoader loader) {
		try {
			Class.forName(name, false, loader);
			return true;
		} catch (ClassNotFoundException e) {
			return false;
		}
	}

	private void fire(MethodHandle eventOf, MethodHandle call, ScreenEvent.Render event) {
		Screen screen = event.getScreen();
		try {
			Event<?> fabricEvent = (Event<?>) eventOf.invokeExact(screen);
			call.invokeExact((Object) fabricEvent.invoker(), screen, (Object) event.getGuiGraphics(), event.getMouseX(), event.getMouseY(), event.getPartialTick());
		} catch (RuntimeException | Error e) {
			throw e;
		} catch (Throwable t) {
			throw new IllegalStateException(t);
		}
	}
}
