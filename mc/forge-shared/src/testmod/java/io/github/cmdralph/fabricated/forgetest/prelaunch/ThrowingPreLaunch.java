package io.github.cmdralph.fabricated.forgetest.prelaunch;

import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;

/**
 * ENTRY-5: a pre-launch entrypoint that fails, run as Forge makes a mod's container: it must be reported like any other
 * entrypoint's failure, and the loading go on. A mod of its own (mc/platform-forge*.gradle's testmodPreLaunchJar), as a
 * failed mod's later entrypoints are skipped, which only a run naming it takes (ci/runs.tsv's testmod:prelaunch): failing
 * before every main entrypoint, it would hide whether a failing main entrypoint is recorded. It depends on nothing.
 */
public final class ThrowingPreLaunch implements PreLaunchEntrypoint {
	@Override
	public void onPreLaunch() {
		throw new IllegalStateException("intentional failure for Fabricated CI");
	}
}
