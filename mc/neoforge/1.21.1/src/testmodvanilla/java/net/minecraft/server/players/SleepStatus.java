package net.minecraft.server.players;

/**
 * Stand-in, never packaged: the game's count of a level's sleeping players as the test mod's access widener leaves it,
 * its {@code sleepingPlayers} public, which the test mod compiles against as a Fabric mod compiles against the game its
 * widener opened (REMAP-7).
 */
public class SleepStatus {
	public int sleepingPlayers;

	public int amountSleeping() {
		return sleepingPlayers;
	}
}
