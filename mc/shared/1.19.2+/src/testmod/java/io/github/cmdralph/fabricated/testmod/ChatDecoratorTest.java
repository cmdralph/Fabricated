package io.github.cmdralph.fabricated.testmod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * CI test mod part for fabric-message-api-v1's {@code ServerMessageDecoratorEvent}, which on Fabric the server's chat
 * decorator runs, for ordinary chat too (CHAT-1): NeoForge and Forge ask their own hook where vanilla asks the server's
 * decorator for an ordinary chat message, so Fabricated runs the server's decorator on what that hook returns. Once the
 * server has started, a player's chat message goes through the platform's decorator as its chat handling asks for it,
 * in the three cases a chat event gives: it passes the message, it changes it, it cancels it. The platform's event must
 * run once for each, with the message the player sent and none of the decoration; a Fabric decorator must run once, as
 * the last step, on the player's message as the platform's event left it, on the server's thread as on Fabric, and not
 * at all for a message the event cancelled (the result is null, as the platform's chat handling drops it). The server's
 * own decorator, which {@code /say} and {@code /msg} ask for, must decorate once and run no chat event. Without the
 * module (Fabricated alone, where nothing decorates) the same cases check that the platform's behaviour is as it was,
 * and the decoration is SKIPPED.
 */
public final class ChatDecoratorTest implements ModInitializer {
	private static final String MODULE = "fabric-message-api-v1";
	private static final String DECORATION = " [fabric]";
	private static final String CHANGE = " [platform]";
	private static final String SENT = "hello";
	/** The item that fails for a Fabric decorator run on another thread than the server's; the log line before it names them. */
	static final String OFF_THREAD = "a Fabric decorator ran off the server's thread";

	/** What the platform's chat event does with the message: nothing, change it, cancel it. */
	private enum Mode {
		PASS, CHANGE, CANCEL
	}

	private static final AtomicReference<Mode> MODE = new AtomicReference<>(Mode.PASS);
	/** The messages the platform's chat event was given, and the Fabric decorator's calls: the sender, and the message it got. */
	private static final List<String> EVENTS = new ArrayList<>();
	private static final List<ServerPlayer> DECORATED_FOR = new ArrayList<>();
	private static final List<String> DECORATED = new ArrayList<>();
	/** The threads other than the server's that a Fabric decorator ran on, in any of the cases. */
	private static final List<String> OTHER_THREADS = new CopyOnWriteArrayList<>();

	@Override
	public void onInitialize() {
		TestPlatform.onChat((player, message) -> {
			EVENTS.add(message.getString());
			return switch (MODE.get()) {
				case PASS -> message;
				case CHANGE -> message.copy().append(CHANGE);
				case CANCEL -> null;
			};
		});
		ServerLifecycleEvents.SERVER_STARTED.register(ChatDecoratorTest::check);
	}

	private static void check(MinecraftServer server) {
		boolean decorating = FabricLoader.getInstance().isModLoaded(MODULE);
		try {
			if (decorating) ChatTestCompat.Event.register((sender, message) -> decorate(server, sender, message));
			List<String> platform = new ArrayList<>();
			List<String> decorated = new ArrayList<>();
			ServerPlayer player = TestPlatform.chatPlayer(server.overworld());
			String after = decorating ? DECORATION : "";
			for (Mode mode : Mode.values()) {
				MODE.set(mode);
				EVENTS.clear();
				DECORATED_FOR.clear();
				DECORATED.clear();
				Component result = TestPlatform.decorateChat(player, Component.literal(SENT));
				String changed = mode == Mode.CHANGE ? CHANGE : "";
				if (!EVENTS.equals(List.of(SENT))) platform.add(mode + ": the platform's chat event ran for " + EVENTS + ", not once for the message sent");
				if (mode == Mode.CANCEL) {
					if (result != null) platform.add("CANCEL: a message the platform's chat event cancelled came back as " + result.getString());
					if (!DECORATED.isEmpty()) decorated.add("CANCEL: a Fabric decorator ran for a message the platform dropped: " + DECORATED);
				} else if (result == null) {
					platform.add(mode + ": the message came back null, as if the platform's chat event cancelled it");
				} else {
					if (!result.getString().equals(SENT + changed + after)) {
						(decorating ? decorated : platform).add(mode + ": the message came back as '" + result.getString() + "', not '" + SENT + changed + after + "'");
					}
					if (decorating && (!DECORATED.equals(List.of(SENT + changed)) || !DECORATED_FOR.equals(List.of(player)))) {
						decorated.add(mode + ": a Fabric decorator ran for " + DECORATED + " for " + DECORATED_FOR.size() + " sender(s), not once for '" + SENT + changed + "' sent by the player");
					}
				}
			}
			// What /say and /msg ask for: the server's decorator, once, and no chat event.
			EVENTS.clear();
			DECORATED_FOR.clear();
			DECORATED.clear();
			Component said = ChatTestCompat.decorate(server, player, Component.literal(SENT));
			if (!EVENTS.isEmpty()) platform.add("the server's own decorator ran the platform's chat event " + EVENTS.size() + " times");
			if (!said.getString().equals(SENT + after)) (decorating ? decorated : platform).add("the server's own decorator gave '" + said.getString() + "', not '" + SENT + after + "'");
			if (decorating && !DECORATED.equals(List.of(SENT))) decorated.add("the server's own decorator ran a Fabric decorator for " + DECORATED + ", not once");
			if (!OTHER_THREADS.isEmpty()) {
				TestMod.LOGGER.info("The Fabric decorator ran on the threads {}", OTHER_THREADS);
				decorated.add(OFF_THREAD);
			}
			TestMod.report("chat platform path", platform, MODULE, Map.of());
			if (decorating) {
				TestMod.report("chat decorator", decorated, MODULE, ChatTestCompat.PROVIDERS_ANSWERS);
			} else {
				TestMod.LOGGER.info("FABRICATED-TEST chat decorator SKIPPED: {} isn't loaded (Fabricated passes it through from Fabric API's jar)", MODULE);
			}
		} catch (RuntimeException | LinkageError e) {
			TestMod.LOGGER.error("FABRICATED-TEST chat decorator FAILED", e);
		} finally {
			MODE.set(Mode.PASS);
		}
	}

	private static Component decorate(MinecraftServer server, ServerPlayer sender, Component message) {
		if (!server.isSameThread()) OTHER_THREADS.add(Thread.currentThread().getName());
		DECORATED_FOR.add(sender);
		DECORATED.add(message.getString());
		return message.copy().append(DECORATION);
	}
}
