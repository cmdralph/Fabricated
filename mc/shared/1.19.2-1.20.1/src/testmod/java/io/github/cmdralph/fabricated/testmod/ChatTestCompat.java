package io.github.cmdralph.fabricated.testmod;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiFunction;

import net.fabricmc.fabric.api.message.v1.ServerMessageDecoratorEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** The chat decorator as 1.19.2 and 1.20.1 have it, for {@link ChatDecoratorTest}: it answers a future of the decorated message. */
final class ChatTestCompat {
	/**
	 * What another mod's fabric-message-api-v1 answers differently, as its source reads (PROVIDER-8): Forgified Fabric
	 * API's for 1.20.1 decorates ordinary chat as a listener of Forge's chat event, which Forge posts on a worker thread.
	 */
	static final Map<String, String> PROVIDERS_ANSWERS = Map.of(ChatDecoratorTest.OFF_THREAD, "it decorates in Forge's chat event, on the thread Forge posts it on");

	private ChatTestCompat() {
	}

	/** The message as the server's own decorator decorates it. */
	static Component decorate(MinecraftServer server, ServerPlayer player, Component message) {
		return await(server, server.getChatDecorator().decorate(player, message));
	}

	/** The future's result, on the server's thread, which goes on with its tasks until it is there: the future may need one. */
	static <T> T await(MinecraftServer server, CompletableFuture<T> future) {
		server.managedBlock(future::isDone);
		return future.join();
	}

	/** Fabric API's event, apart: only this class names it, and it is used with the module alone. */
	static final class Event {
		private Event() {
		}

		static void register(BiFunction<ServerPlayer, Component, Component> decorator) {
			ServerMessageDecoratorEvent.EVENT.register(ServerMessageDecoratorEvent.CONTENT_PHASE,
					(sender, message) -> CompletableFuture.completedFuture(decorator.apply(sender, message)));
		}
	}
}
