package io.github.cmdralph.fabricated.forge;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import io.github.cmdralph.fabricated.core.runtime.EntrypointRunner;
import io.github.cmdralph.fabricated.core.translate.ModsTomlWriter;
import io.github.cmdralph.fabricated.loader.FabricatedState;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.minecraftforge.fml.ModLoadingException;
import net.minecraftforge.fml.ModLoadingStage;
import net.minecraftforge.forgespi.language.IModFileInfo;
import net.minecraftforge.forgespi.language.IModInfo;

/**
 * The Fabric mods' pre-launch entrypoints on Forge, run once, while Forge constructs no mod (ENTRY-5). On Fabric they
 * run alone, on the main thread, before the game. Forge constructs mods side by side on worker threads, and Essential's
 * loader prepares its mixin configs from pre-launch through Mixin without the lock Mixin takes as it applies to a class,
 * so beside another mod's construction the two broke Mixin's state and the game stopped. Forge first makes every mod's
 * container, one after another on the thread that starts mod loading (read in {@code ModLoader} on Forge 43, 47, 52, 61
 * and 64 to 67), and dispatches the construction only then: {@link FabricModContainer} runs them as the last Fabric
 * mod's is made, and Fabricated's in-game mod takes their runner and failures. No lock of Mixin's is held around them: a
 * thread loading a class could then wait for it while holding the class's lock.
 *
 * <p>Every Fabric mod's container is made by then, and its classes connected. Forge's mod list holds none yet
 * ({@code ModList} takes them once all mods' are made): Forge Config API Port's registry, which makes its configs with a
 * mod's container, finds it through {@link FabricModContainer#made}. No container is active (Forge's active namespace is
 * {@code minecraft}).
 */
final class PreLaunch {
	/** The entrypoint runner, which the later entrypoints run with, and the pre-launch ones' failures. */
	record Result(EntrypointRunner runner, List<EntrypointRunner.Failure> failures) {
	}

	private static Result result;
	/** The Fabric mods whose containers Forge has yet to make, read from its list as it makes the first. */
	private static Set<String> awaited;

	private PreLaunch() {
	}

	/**
	 * Notes that Forge has made this Fabric mod's container; whether that was the last one. Forge makes one for each mod
	 * of each file in its list that names Fabricated's loader: read there, not from what discovery handed Forge, of which
	 * it may leave some out.
	 */
	static synchronized boolean isLast(String modId) {
		if (awaited == null) {
			awaited = modFiles().stream()
					.filter(file -> file.requiredLanguageLoaders().stream()
							.anyMatch(loader -> ModsTomlWriter.LANGUAGE_LOADER.equals(loader.languageName())))
					.flatMap(file -> file.getMods().stream()).map(IModInfo::getModId).collect(Collectors.toSet());
		}
		awaited.remove(modId);
		return awaited.isEmpty();
	}

	/** Runs the entrypoints and reports what threw, the first time; returns that run's runner and failures every time. */
	static synchronized Result run(FabricatedState state) {
		if (result != null) return result;
		// Each entrypoint runs with a context class loader that finds Fabric mods' directories, as on Fabric (SCAN-1).
		EntrypointRunner runner = new EntrypointRunner(state.runtime(), ModDirectoryClassLoader.contextHook(state.runtime()));
		// Kept before they run: they never run twice.
		result = new Result(runner, new ArrayList<>());
		try {
			result.failures().addAll(runner.run("preLaunch", PreLaunchEntrypoint.class, PreLaunchEntrypoint::onPreLaunch));
		} catch (VirtualMachineError e) {
			// The JVM's own error stops the loading. Forge would name the mod whose container it is making: name Fabricated.
			throw new ModLoadingException(fabricated(), ModLoadingStage.CONSTRUCT, "fml.modloading.failedtoloadmod", e);
		}
		FabricatedMod.report(state, result.failures(), "pre-launch");
		return result;
	}

	private static IModInfo fabricated() {
		return modFiles().stream().flatMap(file -> file.getMods().stream())
				.filter(mod -> FabricatedMod.MOD_ID.equals(mod.getModId())).findFirst().orElseThrow();
	}

	private static List<IModFileInfo> modFiles() {
		try {
			return ForgeModList.modFiles();
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException("Forge's ModList has no public getModFiles", e);
		}
	}
}
