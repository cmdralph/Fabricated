package io.github.cmdralph.fabricated.forgetest;

import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;

/**
 * ENTRY-5: a pre-launch entrypoint runs with no mod being constructed beside it, as on Fabric, where nothing else runs.
 * Essential's loader prepares mixin configs there through Mixin without its lock. On Forge that is the thread that starts
 * mod loading, while it still makes the mods' containers, before it dispatches the first stage to its worker threads; and
 * every Fabric mod's classes are reached there, nested mods' too, so Fabricated waits for the last Fabric mod's container.
 * It loads nothing of the test mods' or the game's.
 */
public final class ForgePreLaunchTest implements PreLaunchEntrypoint {
	private static final Logger LOGGER = LoggerFactory.getLogger("Fabricated Test");
	private static final String MOD_LOADER = "net.minecraftforge.fml.ModLoader#";

	@Override
	public void onPreLaunch() {
		Set<String> frames = StackWalker.getInstance()
				.walk(stack -> stack.map(frame -> frame.getClassName() + "#" + frame.getMethodName()).collect(Collectors.toSet()));
		if (frames.contains(MOD_LOADER + "gatherAndInitializeMods") && !frames.contains(MOD_LOADER + "dispatchAndHandleError")) {
			LOGGER.info("FABRICATED-TEST pre-launch alone OK");
		} else {
			LOGGER.error("FABRICATED-TEST pre-launch alone FAILED: not run by the thread starting mod loading before it constructs any mod (thread {})",
					Thread.currentThread().getName());
		}
		// A classpath scan's start (SCAN-1), in the test mod and in the mod it nests: one has a later container than the other.
		ClassLoader loader = Thread.currentThread().getContextClassLoader();
		boolean own = loader.getResource("io/github/cmdralph/fabricated/testmod/mixin") != null;
		boolean nested = loader.getResource("io/github/cmdralph/fabricated/forgetest/nested") != null;
		if (own && nested) LOGGER.info("FABRICATED-TEST pre-launch mod directories OK");
		else LOGGER.error("FABRICATED-TEST pre-launch mod directories FAILED: the test mod's {}, its nested mod's {}", own, nested);
	}
}
