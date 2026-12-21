package io.github.cmdralph.fabricated.neoforge.chat;

import net.minecraft.network.chat.ChatDecorator;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

/**
 * The server's chat decorator for ordinary chat (CHAT-1). Vanilla asks {@code MinecraftServer.getChatDecorator} for the
 * decorated message of every chat message a player sends and of {@code /say}, {@code /msg} and the like; NeoForge's chat
 * handling asks its own hook, which runs its chat event, in the place of that call for ordinary chat. Fabric API's
 * {@code ServerMessageDecoratorEvent} runs from what {@code getChatDecorator} returns, so it never ran for ordinary chat.
 * The platform's decorator is followed by the server's own, on the message the platform's event leaves: the event keeps
 * the message the player sent, a message it cancels (null) is dropped as before and decorated by nothing, and the
 * server's decorator (vanilla's, which returns its input, or the one a mod put in its place) runs once, as it does for
 * {@code /say}. A listener that throws throws as it does on Fabric, out of the chat handling.
 */
public final class ServerChatDecoration {
	private ServerChatDecoration() {
	}

	/** The platform's decorator, then the sender's server's, unless the platform dropped the message. */
	public static ChatDecorator after(ChatDecorator platform) {
		return (sender, message) -> {
			Component submitted = platform.decorate(sender, message);
			MinecraftServer server = submitted == null || sender == null ? null : sender.level().getServer();
			return server == null ? submitted : server.getChatDecorator().decorate(sender, submitted);
		};
	}
}
