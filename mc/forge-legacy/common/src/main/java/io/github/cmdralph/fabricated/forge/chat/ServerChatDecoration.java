package io.github.cmdralph.fabricated.forge.chat;

import java.util.concurrent.CompletableFuture;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * The server's chat decorator for ordinary chat (CHAT-1). Vanilla asks {@code MinecraftServer.getChatDecorator} for the
 * decorated message of every chat message a player sends and of {@code /say}, {@code /msg} and the like; Forge 43's and
 * 47's chat handling asks Forge's own decorator, which posts its chat event, in the place of that call for ordinary chat.
 * Fabric API's {@code ServerMessageDecoratorEvent} runs from what {@code getChatDecorator} returns, so it never ran for
 * ordinary chat. The server's decorator (vanilla's, which returns its input, or the one a mod put in its place) follows
 * Forge's here, once, on the message Forge's event leaves; a message the event cancelled (null) stays dropped, decorated
 * by nothing.
 */
public final class ServerChatDecoration {
	private ServerChatDecoration() {
	}

	/**
	 * The message Forge's decorator answers for the player, then decorated by the server's own: on the server's thread,
	 * where vanilla calls it, as Forge posts its event on a worker thread.
	 */
	public static CompletableFuture<Component> then(ServerPlayer player, CompletableFuture<Component> submitted) {
		MinecraftServer server = player == null ? null : player.getServer();
		if (server == null) return submitted;
		return submitted.thenComposeAsync(message -> message == null ? CompletableFuture.completedFuture(null)
				: server.getChatDecorator().decorate(player, message), server);
	}
}
