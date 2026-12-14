package io.github.cmdralph.fabricated.neoforge.rendering;

import java.lang.invoke.LambdaMetafactory;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.GameType;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterHudLayersEvent;
import net.neoforged.neoforge.client.gui.HudLayer;
import net.neoforged.neoforge.client.gui.VanillaHudLayers;

/**
 * Runs {@code fabric-rendering-v1}'s HUD elements ({@code HudElementRegistry}) on NeoForge. Upstream wraps each
 * vanilla HUD call with a mixin; NeoForge draws the HUD as layers instead, so each vanilla layer is wrapped with
 * the Fabric element list of the same vanilla element: what mods attached before or after it, replaced or removed.
 *
 * <p>Upstream's hooks sit inside vanilla's conditions (the HUD shown, the player's game mode), which NeoForge checks
 * inside its layers, so each wrapped layer draws its Fabric elements only where vanilla would draw its element, and
 * else only NeoForge's layer, as it is (HUD-3): a Fabric element attached to a vanilla one was drawn with the HUD hidden
 * (F1), and, for the health bars, the experience level, the held item's name and the spectator tooltip, in game modes
 * where vanilla draws none.
 *
 * <p>Upstream also updates its elements once per frame, from a mixin on the HUD's own update that the plan leaves out
 * with the rest of its HUD mixin: {@link #update} does that, called from Fabricated's mixin on the same method.
 *
 * <p>The module is upstream's code loaded like any Fabric mod, so its classes are looked up by name, and nothing
 * happens when it is not installed.
 */
public final class HudBridge {
	private static final Logger LOGGER = LoggerFactory.getLogger("Fabricated");
	private static final String REGISTRY = "net.fabricmc.fabric.impl.client.rendering.hud.HudElementRegistryImpl";
	private static final String ELEMENT = "net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement";
	private static final String VANILLA_ELEMENTS = "net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements";

	private static final Identifier SPECTATOR_MENU = Identifier.withDefaultNamespace("spectator_menu");
	private static final Identifier HOTBAR = Identifier.withDefaultNamespace("hotbar");
	/** NeoForge's vanilla layer and the ids of Fabric's {@code VanillaHudElements} it draws (except the hotbar, see below). */
	private static final List<Map.Entry<Identifier, Identifier>> LAYERS = List.of(
			Map.entry(VanillaHudLayers.CAMERA_OVERLAYS, Identifier.withDefaultNamespace("misc_overlays")),
			Map.entry(VanillaHudLayers.CROSSHAIR, Identifier.withDefaultNamespace("crosshair")),
			Map.entry(VanillaHudLayers.ARMOR_LEVEL, Identifier.withDefaultNamespace("armor_bar")),
			Map.entry(VanillaHudLayers.PLAYER_HEALTH, Identifier.withDefaultNamespace("health_bar")),
			Map.entry(VanillaHudLayers.FOOD_LEVEL, Identifier.withDefaultNamespace("food_bar")),
			Map.entry(VanillaHudLayers.AIR_LEVEL, Identifier.withDefaultNamespace("air_bar")),
			Map.entry(VanillaHudLayers.VEHICLE_HEALTH, Identifier.withDefaultNamespace("mount_health")),
			Map.entry(VanillaHudLayers.CONTEXTUAL_INFO_BAR_BACKGROUND, Identifier.withDefaultNamespace("info_bar")),
			Map.entry(VanillaHudLayers.EXPERIENCE_LEVEL, Identifier.withDefaultNamespace("experience_level")),
			Map.entry(VanillaHudLayers.CONTEXTUAL_INFO_BAR, Identifier.withDefaultNamespace("info_bar_foreground")),
			Map.entry(VanillaHudLayers.SELECTED_ITEM_NAME, Identifier.withDefaultNamespace("held_item_tooltip")),
			Map.entry(VanillaHudLayers.SPECTATOR_TOOLTIP, Identifier.withDefaultNamespace("spectator_tooltip")),
			Map.entry(VanillaHudLayers.EFFECTS, Identifier.withDefaultNamespace("mob_effects")),
			Map.entry(VanillaHudLayers.BOSS_OVERLAY, Identifier.withDefaultNamespace("boss_bar")),
			Map.entry(VanillaHudLayers.SLEEP_OVERLAY, Identifier.withDefaultNamespace("sleep")),
			Map.entry(VanillaHudLayers.DEMO_OVERLAY, Identifier.withDefaultNamespace("demo_timer")),
			Map.entry(VanillaHudLayers.SCOREBOARD_SIDEBAR, Identifier.withDefaultNamespace("scoreboard")),
			Map.entry(VanillaHudLayers.OVERLAY_MESSAGE, Identifier.withDefaultNamespace("overlay_message")),
			Map.entry(VanillaHudLayers.TITLE, Identifier.withDefaultNamespace("title_and_subtitle")),
			Map.entry(VanillaHudLayers.CHAT, Identifier.withDefaultNamespace("chat")),
			Map.entry(VanillaHudLayers.TAB_LIST, Identifier.withDefaultNamespace("player_list")));
	// Subtitles are not here: upstream's subtitle mixin still applies on NeoForge.

	/** Upstream's per-frame update of its elements, once the layers are wrapped (null while Fabric's HUD is not in use). */
	private static volatile @Nullable MethodHandle update;

	private HudBridge() {
	}

	public static void register(IEventBus modBus) {
		// Last, so the Fabric elements surround whatever NeoForge mods made of the vanilla layers.
		modBus.addListener(EventPriority.LOWEST, RegisterHudLayersEvent.class, HudBridge::wrapLayers);
	}

	/** Updates Fabric's HUD elements, once per frame and even when the HUD is hidden, as upstream does at the end of the HUD's own update. */
	public static void update(DeltaTracker deltaTracker) {
		MethodHandle update = HudBridge.update;
		if (update == null) return;
		try {
			update.invokeExact(deltaTracker);
		} catch (RuntimeException | Error e) {
			throw e;
		} catch (Throwable t) {
			throw new IllegalStateException(t);
		}
	}

	private static void wrapLayers(RegisterHudLayersEvent event) {
		FabricHud hud = FabricHud.find();
		if (hud == null) return;
		update = hud.update;
		for (Map.Entry<Identifier, Identifier> layer : LAYERS) {
			BooleanSupplier shown = shown(layer.getKey());
			event.wrapLayer(layer.getKey(), vanilla -> {
				HudLayer fabric = hud.wrap(layer.getValue(), vanilla);
				if (fabric == vanilla) return vanilla;
				return graphics -> (shown.getAsBoolean() ? fabric : vanilla).render(graphics);
			});
		}
		// NeoForge's hotbar layer draws the spectator menu in spectator mode and the item hotbar otherwise; Fabric has
		// an element for each.
		event.wrapLayer(VanillaHudLayers.HOTBAR, vanilla -> {
			HudLayer spectator = hud.wrap(SPECTATOR_MENU, vanilla);
			HudLayer hotbar = hud.wrap(HOTBAR, vanilla);
			return graphics -> {
				if (HudCompat.guiHidden()) {
					vanilla.render(graphics);
					return;
				}
				(spectating() ? spectator : hotbar).render(graphics);
			};
		});
		LOGGER.debug("Fabric HUD elements run from NeoForge's vanilla HUD layers");
	}

	/**
	 * Whether vanilla draws the element of NeoForge's {@code layer} this frame, where upstream's hook sits: its condition
	 * in NeoForge's {@code Hud.registerVanillaLayers} (the HUD shown; for the health, armour, food and air bars, a game
	 * mode the player can be hurt in), and for three layers the one NeoForge checks inside them, around vanilla's call.
	 */
	private static BooleanSupplier shown(Identifier layer) {
		if (layer.equals(VanillaHudLayers.SLEEP_OVERLAY)) return () -> true;
		if (layer.equals(VanillaHudLayers.PLAYER_HEALTH) || layer.equals(VanillaHudLayers.ARMOR_LEVEL) || layer.equals(VanillaHudLayers.FOOD_LEVEL)
				|| layer.equals(VanillaHudLayers.AIR_LEVEL)) {
			return () -> guiShown() && Minecraft.getInstance().gameMode != null && Minecraft.getInstance().gameMode.canHurtPlayer();
		}
		if (layer.equals(VanillaHudLayers.EXPERIENCE_LEVEL)) {
			return () -> {
				Minecraft minecraft = Minecraft.getInstance();
				return guiShown() && minecraft.gameMode != null && minecraft.gameMode.hasExperience() && minecraft.player != null
						&& minecraft.player.experienceLevel > 0;
			};
		}
		if (layer.equals(VanillaHudLayers.SELECTED_ITEM_NAME)) return () -> guiShown() && !spectating();
		if (layer.equals(VanillaHudLayers.SPECTATOR_TOOLTIP)) return () -> guiShown() && spectating();
		return HudBridge::guiShown;
	}

	private static boolean guiShown() {
		return !HudCompat.guiHidden();
	}

	/** Whether the player's game mode is spectator, which NeoForge's hotbar, held item and spectator tooltip layers check. */
	private static boolean spectating() {
		Minecraft minecraft = Minecraft.getInstance();
		return minecraft.gameMode != null && minecraft.gameMode.getPlayerMode() == GameType.SPECTATOR;
	}

	/**
	 * Upstream's {@code HudElementRegistryImpl}, reached through method handles, and a factory for {@code HudElement}s
	 * that draw a NeoForge layer (a generated class, like a lambda: no reflection per frame). Upstream keeps its vanilla
	 * elements' roots by identity, keyed by the {@code VanillaHudElements} constants, so an element is looked up by the
	 * constant equal to its id ({@code vanillaIds}): an equal id of Fabricated's finds none (HUD-1).
	 */
	private record FabricHud(MethodHandle getRoot, MethodHandle draw, MethodHandle element, MethodHandle update, Map<Identifier, Identifier> vanillaIds) {
		static @Nullable FabricHud find() {
			ClassLoader loader = HudBridge.class.getClassLoader();
			Class<?> registry;
			try {
				registry = Class.forName(REGISTRY, true, loader);
			} catch (ClassNotFoundException e) {
				return null; // fabric-rendering-v1 is not installed
			}
			try {
				Class<?> element = Class.forName(ELEMENT, false, loader);
				Class<?> root = Class.forName(REGISTRY + "$RootLayer", false, loader);
				MethodType drawType = MethodType.methodType(void.class, GuiGraphicsExtractor.class);
				MethodHandles.Lookup lookup = MethodHandles.publicLookup();
				MethodHandle getRoot = lookup.findStatic(registry, "getRoot", MethodType.methodType(root, Identifier.class))
						.asType(MethodType.methodType(Object.class, Identifier.class));
				// RootLayer's method drawing its element list around the vanilla element, by its parameters.
				Method rootDraw = Arrays.stream(root.getMethods())
						.filter(m -> m.getReturnType() == void.class
								&& Arrays.equals(m.getParameterTypes(), new Class<?>[] {GuiGraphicsExtractor.class, element}))
						.findFirst().orElseThrow(() -> new NoSuchMethodException(root.getName() + " has no drawing method"));
				MethodHandle draw = lookup.unreflect(rootDraw)
						.asType(MethodType.methodType(void.class, Object.class, GuiGraphicsExtractor.class, Object.class));
				// HudElement's one abstract method (it implements Updatable, whose update it makes a default).
				element.getMethod("extractRenderState", GuiGraphicsExtractor.class);
				MethodHandle factory = LambdaMetafactory.metafactory(MethodHandles.lookup(), "extractRenderState",
								MethodType.methodType(element, HudLayer.class), drawType,
								lookup.findVirtual(HudLayer.class, "render", drawType), drawType)
						.getTarget().asType(MethodType.methodType(Object.class, HudLayer.class));
				MethodHandle update = lookup.findStatic(registry, "update", MethodType.methodType(void.class, DeltaTracker.class));
				Map<Identifier, Identifier> vanillaIds = new HashMap<>();
				for (Field field : Class.forName(VANILLA_ELEMENTS, true, loader).getFields()) {
					if (Modifier.isStatic(field.getModifiers()) && field.get(null) instanceof Identifier id) vanillaIds.put(id, id);
				}
				return new FabricHud(getRoot, draw, factory, update, vanillaIds);
			} catch (ReflectiveOperationException | java.lang.invoke.LambdaConversionException | LinkageError e) {
				LOGGER.error("fabric-rendering-v1's HUD registry has an unexpected shape; Fabric HUD elements will not be drawn", e);
				return null;
			}
		}

		/** {@code vanilla}, drawn through the Fabric element list of {@code element}, or as is when Fabric has no such element. */
		HudLayer wrap(Identifier element, HudLayer vanilla) {
			Object root;
			Object vanillaElement;
			try {
				root = (Object) getRoot.invokeExact(vanillaIds.getOrDefault(element, element));
				if (root == null) return vanilla;
				vanillaElement = (Object) this.element.invokeExact(vanilla);
			} catch (RuntimeException | Error e) {
				throw e;
			} catch (Throwable t) {
				throw new IllegalStateException("Could not set up Fabric HUD element " + element, t);
			}
			return graphics -> {
				try {
					draw.invokeExact(root, graphics, vanillaElement);
				} catch (RuntimeException | Error e) {
					throw e;
				} catch (Throwable t) {
					throw new IllegalStateException(t);
				}
			};
		}
	}
}
