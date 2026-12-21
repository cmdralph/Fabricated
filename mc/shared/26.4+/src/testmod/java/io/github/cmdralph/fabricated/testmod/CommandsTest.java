package io.github.cmdralph.fabricated.testmod;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;

/**
 * CI test mod part for Fabricated's {@code /fabricated} command, run from the server's console: {@code why} tells this
 * mod's outcome, and {@code disable}/{@code enable} change a mod's entry in {@code config/fabricated.json}. Minecraft
 * 26.4 has no dispatcher to ask for a command's result, so the commands run through the game's own entry for a
 * command line, as a player's chat does, and what each prints is what is read back.
 */
public final class CommandsTest implements ModInitializer {
	/** A mod that isn't installed, so changing its entry changes nothing at the next launch. */
	private static final String DUMMY = "fabricated-ci-dummy";
	private static final Pattern DUMMY_ENTRY = Pattern.compile("\"" + DUMMY + "\": \\{\\s*\"disabled\": (true|false)");

	@Override
	public void onInitialize() {
		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			List<String> failed = new ArrayList<>();
			CommandSourceStack console = server.createCommandSourceStack();
			List<String> printed = new ArrayList<>();
			CommandSourceStack recording = console.withSource(new CommandSource() {
				@Override
				public void sendSystemMessage(Component message) {
					printed.add(message.getString());
				}

				@Override
				public boolean acceptsSuccess() {
					return true;
				}

				@Override
				public boolean acceptsFailure() {
					return true;
				}

				@Override
				public boolean shouldInformAdmins() {
					return false;
				}
			});
			Path config = FabricLoader.getInstance().getConfigDir().resolve("fabricated.json");
			try {
				server.getCommands().performPrefixedCommand(recording, "fabricated why fabricated-testmod");
				if (printed.stream().noneMatch(line -> line.startsWith("fabricated-testmod"))) failed.add("why printed " + printed);
				printed.clear();
				server.getCommands().performPrefixedCommand(recording, "fabricated disable " + DUMMY);
				if (!"true".equals(dummyEntry(config))) failed.add("disable (printed " + printed + ")");
				printed.clear();
				server.getCommands().performPrefixedCommand(recording, "fabricated enable " + DUMMY);
				if (!"false".equals(dummyEntry(config))) failed.add("enable (printed " + printed + ")");
			} catch (IOException | RuntimeException e) {
				failed.add(e.toString());
			}
			if (failed.isEmpty()) {
				TestMod.LOGGER.info("FABRICATED-TEST commands OK");
			} else {
				TestMod.LOGGER.error("FABRICATED-TEST commands FAILED: {}", failed);
			}
		});
	}

	/** Whether the config file disables the dummy mod ("true" or "false"), or null without an entry. */
	private static @Nullable String dummyEntry(Path config) throws IOException {
		Matcher matcher = DUMMY_ENTRY.matcher(Files.readString(config));
		return matcher.find() ? matcher.group(1) : null;
	}
}
