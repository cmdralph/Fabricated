package net.minecraft.util.profiling.jfr.stats;

import java.time.Duration;

import net.minecraft.server.level.ColumnPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkStatus;

/**
 * Stand-in, never packaged: the game's record of a chunk's generation time as the test mod's access widener leaves it,
 * its {@code duration} component's field public, which the test mod compiles against as a Fabric mod compiles against
 * the game its widener opened (REMAP-7).
 */
public final class ChunkGenStat {
	public final Duration duration;

	public ChunkGenStat(Duration duration, ChunkPos chunkPos, ColumnPos worldPos, ChunkStatus status, String level) {
		this.duration = duration;
	}
}
