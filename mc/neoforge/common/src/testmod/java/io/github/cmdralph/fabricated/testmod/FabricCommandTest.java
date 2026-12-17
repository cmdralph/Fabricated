package io.github.cmdralph.fabricated.testmod;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.Commands;

/**
 * CI test mod part for fabric-command-api-v2 (with Fabric API's jar only): a command registered through
 * {@code CommandRegistrationCallback} runs from the server's console.
 */
public final class FabricCommandTest implements ModInitializer {
	private static final String COMMAND = "fabricatedtest";
	private static boolean ran;

	@Override
	public void onInitialize() {
		if (!FabricLoader.getInstance().isModLoaded("fabric-command-api-v2")) return;
		CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, selection) -> dispatcher.register(Commands.literal(COMMAND).executes(context -> {
			ran = true;
			return 1;
		})));
		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), COMMAND);
			if (ran) {
				TestMod.LOGGER.info("FABRICATED-TEST Fabric command registered OK");
			} else {
				TestMod.LOGGER.error("FABRICATED-TEST Fabric command registered FAILED: the server has no command {}", COMMAND);
			}
		});
	}
}
