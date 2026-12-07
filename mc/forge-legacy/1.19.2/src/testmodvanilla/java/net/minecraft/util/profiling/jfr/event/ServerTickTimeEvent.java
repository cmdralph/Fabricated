package net.minecraft.util.profiling.jfr.event;

/**
 * Stand-in, never packaged: the game's JFR event for the server's tick time as the test mod's access widener leaves it,
 * its tick duration no longer final, which the test mod compiles against as a Fabric mod compiles against the game its
 * widener opened (CORPUS-130).
 */
public class ServerTickTimeEvent {
	public long averageTickDurationNanos;

	public ServerTickTimeEvent(float averageTickTime) {
	}
}
