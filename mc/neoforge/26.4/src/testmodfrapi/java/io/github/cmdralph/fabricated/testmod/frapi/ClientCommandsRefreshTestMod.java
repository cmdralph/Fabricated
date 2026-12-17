package io.github.cmdralph.fabricated.testmod.frapi;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

/**
 * Fabric API's {@code ClientCommands.refreshCommandCompletions} (command API), which handles the last commands packet the
 * client received again, in the world the client joined. On NeoForge 26.4 the client's suggestions are made from that
 * packet without vanilla's {@code SuggestionBox.fromPacket}, where upstream's mixin remembers the packet, so the call
 * threw that none was received until Fabricated's mixin tagged the suggestions with it. The call is made once the
 * player has played a few ticks, as the other client checks here are, and not where another mod provides the command API,
 * whose own handling of the packet this isn't a check of.
 */
public final class ClientCommandsRefreshTestMod implements ClientModInitializer {
	private boolean reported;

	@Override
	public void onInitializeClient() {
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (reported || client.player == null || client.player.tickCount <= 40) return;
			reported = true;
			if (FrapiPlatform.isModLoaded("fabric_command_api_v2")) {
				FrapiTestMod.LOGGER.info("FABRICATED-TEST client commands refresh SKIPPED: fabric-command-api-v2 is another mod's, which handles the commands packet its own way");
				return;
			}
			try {
				ClientCommands.refreshCommandCompletions();
				FrapiTestMod.LOGGER.info("FABRICATED-TEST client commands refresh OK");
			} catch (RuntimeException e) {
				FrapiTestMod.LOGGER.error("FABRICATED-TEST client commands refresh FAILED: {}", e.toString());
			}
		});
	}
}
