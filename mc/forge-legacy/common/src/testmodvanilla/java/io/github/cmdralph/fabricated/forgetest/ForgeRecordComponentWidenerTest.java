package io.github.cmdralph.fabricated.forgetest;

import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.fabricmc.api.ModInitializer;
import net.minecraft.util.profiling.jfr.stats.ChunkGenStat;

/**
 * A Fabric mod's access widener line naming a record component's field by its Intermediary name, which Forge 43 and 47
 * give apart per owner: SRG names {@code ChunkGenStat}'s field {@code comp_16} {@code f_185592_}, and the accessor it
 * implements, {@code TimedStat.duration()}, {@code m_183571_} (REMAP-7). The line kept {@code comp_16}, which Forge's
 * class hasn't got, and was left out, so the field stayed private and the mod's code reading it threw
 * {@code IllegalAccessError}. The code reads the field of a record it makes.
 */
public final class ForgeRecordComponentWidenerTest implements ModInitializer {
	private static final Logger LOGGER = LoggerFactory.getLogger("fabricated_testmod");

	@Override
	public void onInitialize() {
		try {
			Duration duration = Duration.ofMillis(7);
			ChunkGenStat stat = new ChunkGenStat(duration, null, null, null, "fabricated");
			if (stat.duration == duration) {
				LOGGER.info("FABRICATED-TEST field widened by an owner-keyed intermediary name OK");
			} else {
				LOGGER.error("FABRICATED-TEST field widened by an owner-keyed intermediary name FAILED: the field holds {}", stat.duration);
			}
		} catch (RuntimeException | LinkageError e) {
			LOGGER.error("FABRICATED-TEST field widened by an owner-keyed intermediary name FAILED", e);
		}
	}
}
