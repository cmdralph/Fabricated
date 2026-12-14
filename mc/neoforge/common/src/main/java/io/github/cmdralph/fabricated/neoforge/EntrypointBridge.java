package io.github.cmdralph.fabricated.neoforge;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.github.cmdralph.fabricated.core.config.FabricatedConfig;
import io.github.cmdralph.fabricated.core.runtime.EntrypointRunner;
import io.github.cmdralph.fabricated.core.metadata.ModIds;
import io.github.cmdralph.fabricated.diagnostics.CrashDiagnostics;
import io.github.cmdralph.fabricated.loader.EarlyFreeze;
import io.github.cmdralph.fabricated.loader.FabricatedState;
import io.github.cmdralph.fabricated.neoforge.fluid.FabricFluidCompat;
import io.github.cmdralph.fabricated.neoforge.item.CreativeTabOrder;
import io.github.cmdralph.fabricated.neoforge.objectbuilder.ObjectBuilderBridge;
import io.github.cmdralph.fabricated.neoforge.registry.FabricTableEntries;
import io.github.cmdralph.fabricated.neoforge.registry.ProviderArgumentTypes;
import io.github.cmdralph.fabricated.neoforge.registry.ProviderDataPackRegistries;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.ModLoader;
import net.neoforged.fml.ModLoadingContext;
import net.neoforged.fml.ModLoadingIssue;
import net.neoforged.neoforge.data.loading.DatagenModLoader;
import net.neoforged.neoforge.registries.GameData;

/**
 * Runs Fabric's built-in entrypoints once, in Fabric dependency order: {@code preLaunch}, then all
 * {@code main}, then all {@code client} (client) or {@code server} (dedicated server), matching Fabric
 * Loader's ordering. While a mod's entrypoint runs, NeoForge's mod loading context points at that mod
 * so NeoForge attributes registrations and errors correctly.
 *
 * <p>NeoForge builds and registers mods before it creates {@code Minecraft}, while Fabric Loader runs every
 * initializer from {@code Minecraft}'s constructor, once {@code Minecraft.getInstance()} is set. {@code preLaunch} runs
 * in NeoForge's RegisterEvent loop. On a client, {@code main} and {@code client} run where Fabric runs them
 * ({@link #runClientEntrypoints()}), since mods use the instance there (CORPUS-16), with the registries opened again
 * (Fabric API freezes them only after the client initializers); what NeoForge fills once, as its registration events
 * end, then takes what they registered ({@link #registerLate()}). On a dedicated server, and in a data run, where
 * no {@code Minecraft} comes, {@code main} and {@code server} run in the RegisterEvent loop, where Fabric content can
 * be registered.
 */
public final class EntrypointBridge {
	private static final Logger LOGGER = LoggerFactory.getLogger("Fabricated");
	private static final String MESSAGE = "§e[Fabricated]§r {0}";
	/** The bridge whose client entrypoints are still to run. */
	private static volatile EntrypointBridge pendingClient;
	/** Set once Fabric mods' main entrypoints have run. */
	private static volatile boolean mainEntrypointsRan;
	/** Set once a Fabric mod's entrypoint has failed. */
	private static volatile boolean entrypointFailed;
	/** The thread running a Fabric mod's entrypoint, while one runs. */
	private static volatile Thread entrypointThread;

	private final FabricatedState state;
	private final Dist dist;
	private boolean ran;
	/** Whether {@code main} waits for {@code Minecraft}'s constructor, with {@code client}. */
	private boolean mainWithClient;
	private EntrypointRunner runner;
	private final List<EntrypointRunner.Failure> failures = new ArrayList<>();
	private long nanos;

	EntrypointBridge(FabricatedState state, Dist dist) {
		this.state = state;
		this.dist = dist;
	}

	synchronized void runOnce() {
		if (ran) return;
		ran = true;
		long start = System.nanoTime();

		runner = new EntrypointRunner(state.runtime(), new EntrypointRunner.ContextHook() {
			// Restored after each entrypoint: Fabricated's own in the RegisterEvent loop, none in Minecraft's constructor.
			private ModContainer previous;
			// And the thread's context class loader, which finds Fabric mods' directories meanwhile (SCAN-1).
			private ClassLoader previousLoader;
			private ModDirectoryClassLoader loader;

			@Override
			public void enter(String modId) {
				entrypointThread = Thread.currentThread();
				previous = ModLoadingContext.get().getActiveContainer();
				container(modId).ifPresent(c -> ModLoadingContext.get().setActiveContainer(c));
				Thread thread = Thread.currentThread();
				previousLoader = thread.getContextClassLoader();
				if (previousLoader == null) return;
				if (loader == null || loader.getParent() != previousLoader) loader = new ModDirectoryClassLoader(previousLoader, state.runtime());
				thread.setContextClassLoader(loader);
			}

			@Override
			public void exit() {
				ModLoadingContext.get().setActiveContainer(previous);
				Thread.currentThread().setContextClassLoader(previousLoader);
				entrypointThread = null;
			}
		});

		FabricTableEntries.recordVanilla();
		record(runner.run("preLaunch", PreLaunchEntrypoint.class, PreLaunchEntrypoint::onPreLaunch));
		if (dist.isClient()) {
			mainWithClient = !DatagenModLoader.isRunningDataGen();
			if (!mainWithClient) runMain();
			nanos = System.nanoTime() - start;
			pendingClient = this;
			return;
		}
		runMain();
		record(runner.run("server", DedicatedServerModInitializer.class, DedicatedServerModInitializer::onInitializeServer));
		nanos = System.nanoTime() - start;
		finish();
	}

	private void runMain() {
		record(runner.run("main", ModInitializer.class, ModInitializer::onInitialize));
		mainEntrypointsRan = true;
		EarlyFreeze.mainEntrypointsRan();
	}

	private void record(List<EntrypointRunner.Failure> more) {
		failures.addAll(more);
		if (!more.isEmpty()) entrypointFailed = true;
	}

	/**
	 * Whether Fabric mods' main entrypoints are still to run: from the game's start, through vanilla's bootstrap, which
	 * freezes the registries before any mod is constructed (CORPUS-31), to NeoForge's registration events on a dedicated
	 * server, or {@code Minecraft}'s constructor on a client. On Fabric, Fabric API leaves the registries open until then.
	 */
	public static boolean mainEntrypointsPending() {
		return !mainEntrypointsRan && FabricatedState.get() != null;
	}

	/** Whether the calling thread is running a Fabric mod's entrypoint (its initializer, or code it calls). */
	public static boolean inFabricEntrypoint() {
		return entrypointThread == Thread.currentThread();
	}

	/**
	 * Called as a registry freezes after the main entrypoints, with the intrusive holders nothing registered: whether to
	 * drop them, so the freeze passes. Only once a Fabric mod's entrypoint has failed (CORPUS-42): content that mod built
	 * before failing is never registered, and vanilla's check would stop the game for a mod already marked as failed.
	 * Otherwise vanilla's check stands, as on Fabric.
	 */
	public static boolean dropLeftoverHolders(Object registry, Collection<?> holders) {
		if (!entrypointFailed) return false;
		String text = registry + " had " + holders.size() + " entr" + (holders.size() == 1 ? "y" : "ies")
				+ " built but never registered, left by a Fabric mod whose entrypoint failed; dropped so the game can start: " + holders;
		LOGGER.error("{}", text);
		FabricatedState state = FabricatedState.get();
		if (state != null) state.report().line("Entrypoint failures", text);
		return true;
	}

	/** Runs the main and client entrypoints (once); called from {@code Minecraft}'s constructor where Fabric Loader runs them. */
	public static void runClientEntrypoints() {
		EntrypointBridge bridge = pendingClient;
		pendingClient = null;
		if (bridge != null) bridge.runClient();
	}

	private synchronized void runClient() {
		long start = System.nanoTime();
		state.runtime().setGameInstance(ClientSupport.gameInstance());
		// Fabric API freezes the registries after the client initializers, and mods register content up to there (in
		// main initializers, and some in client ones: Xaero's Minimap its effect). NeoForge froze them before Minecraft
		// existed: they are opened for these initializers and frozen again as NeoForge freezes them, which renews the
		// snapshot it restores on leaving a server.
		GameData.unfreezeData();
		try {
			if (mainWithClient) runMain();
			record(runner.run("client", ClientModInitializer.class, ClientModInitializer::onInitializeClient));
			registerLate();
			// The argument types the initializers registered through another mod's command API, which registers them only
			// in a registration event that has passed by now (Forgified Fabric API's, PROVIDER-12).
			if (state.providedElsewhere("fabric-command-api-v2")) {
				ProviderArgumentTypes.registerLate("fabric-command-api-v2", problem -> state.report().line("Registries", problem));
			}
		} finally {
			GameData.freezeData();
		}
		nanos += System.nanoTime() - start;
		finish();
	}

	/**
	 * Hands what Fabric mods registered after NeoForge's registration events to what NeoForge fills once, as they end:
	 * default attributes and spawn placements, fluid types, and the creative tabs' order. Run with the registries open,
	 * before NeoForge freezes them again (which checks that every living entity type has attributes).
	 */
	private static void registerLate() {
		ObjectBuilderBridge.registerLate();
		FabricFluidCompat.registerLate();
		CreativeTabOrder.sortLate();
	}

	private void finish() {
		FabricatedConfig.EntrypointFailure policy = state.config().onEntrypointFailure();
		for (EntrypointRunner.Failure failure : failures) {
			String text = "Fabric mod " + failure.describe() + ". "
					+ (policy == FabricatedConfig.EntrypointFailure.ERROR
							? "Fix: update the mod, or disable it with \"mods\": {\"" + failure.modId() + "\": {\"disabled\": true}} in config/fabricated.json."
							: "The mod was marked as failed and the game continues; parts of it may not work.");
			LOGGER.error("{}", text, failure.error());
			state.report().line("Entrypoint failures", text);
			// A mixin that failed as Mixin applied it to a class the entrypoint loaded: left out from the next launch on (APPLY-1).
			CrashDiagnostics.record(failure.error());
			ModLoadingIssue issue = (policy == FabricatedConfig.EntrypointFailure.ERROR
					? ModLoadingIssue.error(MESSAGE, text)
					: ModLoadingIssue.warning(MESSAGE, text)).withCause(failure.error());
			Optional<? extends ModContainer> container = container(failure.modId());
			if (container.isPresent()) issue = issue.withAffectedMod(container.get().getModInfo());
			ModLoader.addLoadingIssue(issue);
		}
		LOGGER.info("Fabricated ran Fabric entrypoints for {} mod(s) in {} ms ({} failure(s))",
				state.mods().size(), nanos / 1_000_000, failures.size());
		// The data-pack registries the initializers made through another mod's registry sync, which hands NeoForge only
		// those it had before them (Forgified Fabric API's on 1.21.1, PROVIDER-11).
		if (state.providedElsewhere("fabric-registry-sync-v0")) {
			ProviderDataPackRegistries.addLate("fabric-registry-sync-v0", problem -> state.report().line("Registries", problem));
		}
		Set<String> failed = new HashSet<>();
		for (EntrypointRunner.Failure failure : failures) failed.add(failure.modId());
		state.api().markEntrypointsComplete(failed, (action, error) -> {
			String text = "An action waiting for Fabric mods' initializers (" + action.getClass().getName() + ") threw " + error;
			LOGGER.error("{}", text, error);
			ModLoader.addLoadingIssue(ModLoadingIssue.warning(MESSAGE, text).withCause(error));
		});
		// Rewritten when loading completes; written now too, in case the game stops before that.
		if (!failures.isEmpty()) state.writeReport();
	}

	/** Records timings and writes the final report once loading has completed. */
	synchronized void complete() {
		if (runner != null) {
			for (Map.Entry<String, Long> e : runner.timings().entrySet()) {
				if (e.getValue() >= 50) state.report().line("Slow entrypoints (50 ms or more)", e.getKey() + ": " + e.getValue() + " ms");
			}
		}
		state.writeReport();
	}

	private static Optional<? extends ModContainer> container(String fabricModId) {
		return ModList.get().getModContainerById(ModIds.toNeoForgeId(fabricModId));
	}
}
