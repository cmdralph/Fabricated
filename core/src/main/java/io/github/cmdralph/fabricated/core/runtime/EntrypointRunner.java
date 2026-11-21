package io.github.cmdralph.fabricated.core.runtime;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Predicate;

import io.github.cmdralph.fabricated.core.report.KnownLimits;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.MappingResolver;

/**
 * Runs the {@code main}, {@code client} and {@code server} entrypoints once, in mod load order, with a
 * per-entrypoint guard. A failing mod is recorded and its later entrypoints are skipped; what happens
 * next (error screen or continue) is decided by the caller from the failures {@link #run} returns.
 */
public final class EntrypointRunner {
	/** Lets the platform glue attribute work to the right mod (e.g. NeoForge's ModLoadingContext). */
	public interface ContextHook {
		void enter(String modId);

		void exit();
	}

	/** One entrypoint that threw. */
	public record Failure(String modId, String key, String definition, Throwable error, KnownLimits.Side side) {
		/** A failure on a side nothing is known of. */
		public Failure(String modId, String key, String definition, Throwable error) {
			this(modId, key, definition, error, KnownLimits.Side.UNKNOWN);
		}

		/** What threw, at the root of its causes, and the known limit it is ({@link KnownLimits}). */
		public String describe() {
			Throwable root = error;
			while (root.getCause() != null && root.getCause() != root) root = root.getCause();
			String limit = KnownLimits.ofFailure(root, side);
			return modId + ": " + key + " entrypoint " + definition + " threw " + root.getClass().getName()
					+ (root.getMessage() != null ? ": " + root.getMessage() : "") + (limit == null ? "" : ". " + limit);
		}
	}

	private final FabricLoaderRuntime runtime;
	private final ContextHook hook;
	private final Set<String> failedMods = ConcurrentHashMap.newKeySet();
	private final Map<String, Long> timings = Collections.synchronizedMap(new LinkedHashMap<>());

	public EntrypointRunner(FabricLoaderRuntime runtime, ContextHook hook) {
		this.runtime = runtime;
		this.hook = hook;
	}

	/**
	 * Runs every entrypoint declared under {@code key}.
	 *
	 * @return failures that occurred during this phase
	 */
	public <T> List<Failure> run(String key, Class<T> type, Consumer<? super T> invoker) {
		List<Failure> phase = new ArrayList<>();
		for (FabricLoaderRuntime.Declared d : runtime.declared(key)) {
			String modId = d.mod().getMetadata().getId();
			if (failedMods.contains(modId)) continue;
			long start = System.nanoTime();
			hook.enter(modId);
			PlatformIdRegistrations.running(modId, key);
			try {
				T instance = runtime.instantiate(d, type);
				invoker.accept(instance);
			} catch (Throwable t) {
				VirtualMachineError fatal = fatalCause(t);
				if (fatal != null) throw fatal;
				phase.add(new Failure(modId, key, d.spec().value(), t, side()));
				failedMods.add(modId);
			} finally {
				PlatformIdRegistrations.running(null, null);
				hook.exit();
				timings.merge(modId + " (" + key + ")", (System.nanoTime() - start) / 1_000_000, Long::sum);
			}
		}
		return phase;
	}

	/** The side the entrypoints run on, as the report's known limits read it ({@link KnownLimits.Side}). */
	private KnownLimits.Side side() {
		return side(runtime.getEnvironmentType(), runtime.getMappingResolver());
	}

	/** The side of {@code env} with {@code resolver}'s game classes this side hasn't got; a table failing to load tells none. */
	static KnownLimits.Side side(EnvType env, MappingResolver resolver) {
		Predicate<String> otherSide = resolver instanceof MappingResolvers.SideClasses classes ? name -> {
			try {
				return classes.otherSideOnly(name);
			} catch (RuntimeException e) {
				return false;
			}
		} : name -> false;
		return new KnownLimits.Side(env == EnvType.SERVER, otherSide);
	}

	/**
	 * The failure of the JVM itself (out of memory, an internal error) in {@code t} or its causes, or null. Reflection and
	 * language adapters wrap what a mod's constructor or static initializer throws. A stack overflow is the mod's own.
	 */
	public static VirtualMachineError fatalCause(Throwable t) {
		// Bounded: a cause chain can loop.
		for (int depth = 0; t != null && depth < 16; t = t.getCause(), depth++) {
			if (t instanceof VirtualMachineError vme && !(t instanceof StackOverflowError)) return vme;
		}
		return null;
	}

	/** Milliseconds spent per mod and entrypoint key. */
	public Map<String, Long> timings() {
		synchronized (timings) {
			return Map.copyOf(timings);
		}
	}
}
