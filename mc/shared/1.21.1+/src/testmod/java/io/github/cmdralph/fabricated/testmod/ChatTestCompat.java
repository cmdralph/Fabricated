package io.github.cmdralph.fabricated.testmod;

import java.util.Map;
import java.util.function.BiFunction;

import net.fabricmc.fabric.api.message.v1.ServerMessageDecoratorEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** The chat decorator as 1.21.1 and later have it, for {@link ChatDecoratorTest}: it answers the decorated message. */
final class ChatTestCompat {
	/** What another mod's fabric-message-api-v1 answers differently, as its source reads (PROVIDER-8). */
	static final Map<String, String> PROVIDERS_ANSWERS = Map.of();

	private ChatTestCompat() {
	}

	/** The message as the server's own decorator decorates it. */
	static Component decorate(MinecraftServer server, ServerPlayer player, Component message) {
		return server.getChatDecorator().decorate(player, message);
	}

	/** Fabric API's event, apart: only this class names it, and it is used with the module alone. */
	static final class Event {
		private Event() {
		}

		static void register(BiFunction<ServerPlayer, Component, Component> decorator) {
			ServerMessageDecoratorEvent.EVENT.register(ServerMessageDecoratorEvent.CONTENT_PHASE, decorator::apply);
		}
	}
}
