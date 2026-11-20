package io.github.cmdralph.fabricated.core.runtime;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The entries in the platform's own namespace that Fabric mods' entrypoints registered, each with the mod whose
 * entrypoint was running ({@link EntrypointRunner}), for a failure as the platform registers such an entry again
 * (CORPUS-121): Porting Lib's loot module, in Create 0.5's Fabric build, registers Forge's own
 * {@code forge:loot_table_id} from its main entrypoint, and Forge 43 registers it later, which Fabric API's registry
 * sync refuses, stopping the game with an error naming only the entry ({@code KnownLimits.ofRegisteredAgain}). Only
 * what a Fabric mod's entrypoint registers on its own thread is recorded, the first mod for each entry.
 */
public final class PlatformIdRegistrations {
	private static final ThreadLocal<String> RUNNING = new ThreadLocal<>();
	private static final Map<String, String> REGISTRANTS = new ConcurrentHashMap<>();

	private PlatformIdRegistrations() {
	}

	/** The Fabric mod whose entrypoint this thread runs, or null once it has run. */
	static void running(String modId) {
		if (modId == null) RUNNING.remove();
		else RUNNING.set(modId);
	}

	/** Whether a Fabric mod's entrypoint runs on this thread, so a registration may be recorded: the platform's hook asks first. */
	public static boolean recording() {
		return RUNNING.get() != null;
	}

	/**
	 * An entry registered into {@code registry} as {@code id} (both {@code namespace:path}), recorded where a Fabric
	 * mod's entrypoint runs on this thread and the id is in {@code platformNamespace}.
	 */
	public static void registered(String registry, String id, String platformNamespace) {
		String mod = RUNNING.get();
		if (mod != null && id != null && registry != null && id.startsWith(platformNamespace + ":")) REGISTRANTS.putIfAbsent(registry + " " + id, mod);
	}

	/** The Fabric mod whose entrypoint registered the platform's entry {@code id} into {@code registry}, or null. */
	public static String registrant(String registry, String id) {
		return REGISTRANTS.get(registry + " " + id);
	}

	/** Forgets what was recorded (tests). */
	static void clear() {
		REGISTRANTS.clear();
		RUNNING.remove();
	}
}
