package io.github.cmdralph.fabricated.testmod;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.fabricmc.api.ModInitializer;
import net.minecraft.server.players.SleepStatus;

/**
 * A Fabric mod's access widener line naming a field by an Intermediary name that Minecraft 1.21.1's names give to more
 * than one member: {@code field_28867} is {@code SleepStatus.sleepingPlayers}, and an item of {@code Items} (REMAP-7). The
 * test mod's line names the field as a Fabric mod's widener does, by Intermediary's names; it kept {@code field_28867},
 * which NeoForge's class hasn't got, and was left out, so the field stayed private and the mod's code using it threw
 * {@code IllegalAccessError}. The code writes the field and the game's own method reads it back.
 */
public final class OwnerKeyedWidenerTest implements ModInitializer {
	private static final Logger LOGGER = LoggerFactory.getLogger("fabricated_testmod");

	@Override
	public void onInitialize() {
		try {
			SleepStatus status = new SleepStatus();
			status.sleepingPlayers = 3;
			if (status.amountSleeping() == 3 && status.sleepingPlayers == 3) {
				LOGGER.info("FABRICATED-TEST field widened by an owner-keyed intermediary name OK");
			} else {
				LOGGER.error("FABRICATED-TEST field widened by an owner-keyed intermediary name FAILED: the game counts {} sleeping", status.amountSleeping());
			}
		} catch (RuntimeException | LinkageError e) {
			LOGGER.error("FABRICATED-TEST field widened by an owner-keyed intermediary name FAILED", e);
		}
	}
}
