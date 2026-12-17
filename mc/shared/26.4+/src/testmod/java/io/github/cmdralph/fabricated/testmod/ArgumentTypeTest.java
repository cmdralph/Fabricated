package io.github.cmdralph.fabricated.testmod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.SerializableArgument;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

/**
 * CI test mod part for command argument types on Minecraft 26.4, where Fabric API has no argument type registry and a mod
 * registers its {@code SerializableArgument.Type} in the game's own: the main initializer registers one, as Fabric mods
 * do, which needs the registry open while the initializer runs (on a dedicated server, in NeoForge's registration events;
 * on a client, in {@code Minecraft}'s constructor, after them), and as the server starts it must be in the registry. A
 * command taking it is registered too, through the platform's command registration, so the server turns the command
 * tree into the one it sends players with it, which fails for an argument the game doesn't know.
 *
 * <p>Skipped without {@code fabric-command-api-v2} (Fabricated alone), as the module's own checks are.
 */
public final class ArgumentTypeTest implements ModInitializer {
	static final Identifier ID = TestCompat.id("fabricated_testmod", "word");
	private static final String MODULE = "fabric-command-api-v2";

	@Override
	public void onInitialize() {
		if (!FabricLoader.getInstance().isModLoaded(MODULE)) {
			TestMod.LOGGER.info("FABRICATED-TEST argument type SKIPPED: {} isn't loaded (Fabricated passes it through from Fabric API's jar)", MODULE);
			return;
		}
		List<String> failed = new ArrayList<>();
		try {
			Registry.register(BuiltInRegistries.COMMAND_ARGUMENT_TYPE, ID, WordArgument.TYPE);
		} catch (RuntimeException e) {
			failed.add("registering it threw " + e);
		}
		TestPlatform.registerCommands(dispatcher -> dispatcher.register(
				Commands.literal("fabricated_testmod_word").then(Commands.argument("word", WordArgument.INSTANCE.toBrigadier()).executes(context -> 1))));
		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			List<String> missing = new ArrayList<>(failed);
			if (BuiltInRegistries.COMMAND_ARGUMENT_TYPE.getValue(ID) != WordArgument.TYPE) missing.add("not in the argument type registry");
			TestMod.report("argument type", missing, MODULE, Map.of());
		});
	}

	/** One word, as {@code StringArgument.word()} reads it. */
	public static final class WordArgument implements SerializableArgument.ContextFree<String> {
		static final WordArgument INSTANCE = new WordArgument();
		static final SerializableArgument.Type<WordArgument> TYPE = SerializableArgument.singletonType(INSTANCE);

		@Override
		public String parse(StringReader reader) throws CommandSyntaxException {
			return reader.readUnquotedString();
		}

		@Override
		public SerializableArgument.Type<WordArgument> type() {
			return TYPE;
		}
	}
}
