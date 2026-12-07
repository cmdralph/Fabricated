package io.github.cmdralph.fabricated.forgetest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.fabricmc.api.ModInitializer;
import net.minecraft.util.profiling.jfr.event.ServerTickTimeEvent;

/**
 * A Fabric mod's access widener line naming a field of a class the official jar keeps unobfuscated, by the official
 * name Fabric mods use, which Forge 43 gives an SRG name (PLAIN-2): the test mod's makes the game's JFR event
 * {@code ServerTickTimeEvent.averageTickDurationNanos} ({@code f_195599_} on Forge 43) mutable, and its code writes the
 * field, as ImmediatelyFast's line opens {@code GlStateManager.BLEND} for its own reads (CORPUS-130). The line kept the
 * official name, which Forge 43's class hasn't got, and was left out, so the field stayed final and the write threw
 * IllegalAccessError. The event is the one class of the kind a dedicated server has; it is made, never committed.
 */
public final class ForgeOfficialNameWidenerTest implements ModInitializer {
	private static final Logger LOGGER = LoggerFactory.getLogger("fabricated_testmod");

	@Override
	public void onInitialize() {
		try {
			ServerTickTimeEvent event = new ServerTickTimeEvent(20.0F);
			event.averageTickDurationNanos = 42L;
			if (event.averageTickDurationNanos == 42L) {
				LOGGER.info("FABRICATED-TEST field widened by its official name OK");
			} else {
				LOGGER.error("FABRICATED-TEST field widened by its official name FAILED: it holds {}", event.averageTickDurationNanos);
			}
		} catch (RuntimeException | LinkageError e) {
			LOGGER.error("FABRICATED-TEST field widened by its official name FAILED", e);
		}
	}
}
