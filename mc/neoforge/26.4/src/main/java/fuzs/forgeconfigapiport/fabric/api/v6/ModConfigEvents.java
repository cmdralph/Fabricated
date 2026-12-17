package fuzs.forgeconfigapiport.fabric.api.v6;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import io.github.cmdralph.fabricated.neoforge.config.ForgeConfigApiPortBridge;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.neoforged.fml.config.ModConfig;

/** Version 6 of Forge Config API Port's per-mod config events, fired from NeoForge's {@code ModConfigEvent}s on the mod's bus. */
public final class ModConfigEvents {
	private static final Map<String, Events> EVENTS = new ConcurrentHashMap<>();

	private ModConfigEvents() {
	}

	public static Event<Loading> loading(String modId) {
		return events(Objects.requireNonNull(modId, "mod id is null")).loading();
	}

	public static Event<Reloading> reloading(String modId) {
		return events(Objects.requireNonNull(modId, "mod id is null")).reloading();
	}

	public static Event<Unloading> unloading(String modId) {
		return events(Objects.requireNonNull(modId, "mod id is null")).unloading();
	}

	private static Events events(String modId) {
		return EVENTS.computeIfAbsent(modId, id -> {
			Events events = new Events(
					EventFactory.createArrayBacked(Loading.class, listeners -> config -> {
						for (Loading l : listeners) l.onModConfigLoading(config);
					}),
					EventFactory.createArrayBacked(Reloading.class, listeners -> config -> {
						for (Reloading l : listeners) l.onModConfigReloading(config);
					}),
					EventFactory.createArrayBacked(Unloading.class, listeners -> config -> {
						for (Unloading l : listeners) l.onModConfigUnloading(config);
					}));
			ForgeConfigApiPortBridge.forward(id, config -> events.loading().invoker().onModConfigLoading(config),
					config -> events.reloading().invoker().onModConfigReloading(config),
					config -> events.unloading().invoker().onModConfigUnloading(config));
			return events;
		});
	}

	private record Events(Event<Loading> loading, Event<Reloading> reloading, Event<Unloading> unloading) {
	}

	@FunctionalInterface
	public interface Loading {
		void onModConfigLoading(ModConfig modConfig);
	}

	@FunctionalInterface
	public interface Reloading {
		void onModConfigReloading(ModConfig modConfig);
	}

	@FunctionalInterface
	public interface Unloading {
		void onModConfigUnloading(ModConfig modConfig);
	}
}
