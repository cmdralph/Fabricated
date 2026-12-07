package io.github.cmdralph.fabricated.core.runtime;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The entries in the platform's own namespace registered while Fabric mods' entrypoints ran ({@link EntrypointRunner}),
 * each with the mod whose entrypoint ran and the stack frames of the call, for a failure as the platform registers such
 * an entry again (CORPUS-121): Porting Lib's loot module, in Create 0.5's Fabric build, registers Forge's own
 * {@code forge:loot_table_id} from its main entrypoint, and Forge 43 registers it later, which Fabric API's registry
 * sync refuses, stopping the game with an error naming only the entry ({@code KnownLimits.ofRegisteredAgain}). The
 * frames tell whose code made the call where it isn't the entrypoint's mod's (a class of another mod initialized as
 * the entrypoint ran), as the diagnostics block reads them ({@code DiagnosticsBlock.registrant}). Only what is
 * registered on the entrypoint's own thread is recorded, the first registration of each entry.
 */
public final class PlatformIdRegistrations {
	/** The most frames recorded of a call, from the registration down to the entrypoint. */
	static final int MAX_FRAMES = 64;
	private static final StackWalker WALKER = StackWalker.getInstance();
	private static final ThreadLocal<Running> RUNNING = new ThreadLocal<>();
	private static final Map<String, Registration> REGISTRANTS = new ConcurrentHashMap<>();

	private record Running(String modId, String entrypoint) {
	}

	/**
	 * A registration of the platform's entry while a Fabric mod's entrypoint ran.
	 *
	 * @param modId      the mod whose entrypoint ran
	 * @param entrypoint that entrypoint's key ({@code main}, {@code client}, {@code server})
	 * @param frames     the call's stack frames, the innermost first, from the platform's hook down to the
	 *                   entrypoint, at most {@link #MAX_FRAMES}
	 */
	public record Registration(String modId, String entrypoint, List<StackTraceElement> frames) {
		public Registration {
			frames = List.copyOf(frames);
		}
	}

	private PlatformIdRegistrations() {
	}

	/** The Fabric mod whose {@code entrypoint} entrypoint this thread runs, or null (either) once it has run. */
	static void running(String modId, String entrypoint) {
		if (modId == null) RUNNING.remove();
		else RUNNING.set(new Running(modId, entrypoint));
	}

	/** Whether a Fabric mod's entrypoint runs on this thread, so a registration may be recorded: the platform's hook asks first. */
	public static boolean recording() {
		return RUNNING.get() != null;
	}

	/**
	 * An entry registered into {@code registry} as {@code id} (both {@code namespace:path}), recorded with the call's
	 * frames where a Fabric mod's entrypoint runs on this thread, the id is in {@code platformNamespace} and the entry
	 * wasn't recorded before. The platform's hook calls it, as the registration starts.
	 */
	public static void registered(String registry, String id, String platformNamespace) {
		Running running = RUNNING.get();
		if (running == null || id == null || registry == null || !id.startsWith(platformNamespace + ":")) return;
		String key = registry + " " + id;
		if (REGISTRANTS.containsKey(key)) return;
		// Past this class's own frames: the platform's hook, the game's registration, the code that called it, and so on
		// down to the runner.
		List<StackTraceElement> frames = WALKER.walk(s -> s
				.dropWhile(f -> f.getClassName().equals(PlatformIdRegistrations.class.getName()))
				.takeWhile(f -> !f.getClassName().equals(EntrypointRunner.class.getName()))
				.limit(MAX_FRAMES)
				.map(StackWalker.StackFrame::toStackTraceElement)
				.toList());
		REGISTRANTS.putIfAbsent(key, new Registration(running.modId(), running.entrypoint(), frames));
	}

	/** The registration of the platform's entry {@code id} into {@code registry} as a Fabric mod's entrypoint ran, or null. */
	public static Registration registrant(String registry, String id) {
		return REGISTRANTS.get(registry + " " + id);
	}

	/** Forgets what was recorded (tests). */
	static void clear() {
		REGISTRANTS.clear();
		RUNNING.remove();
	}
}
