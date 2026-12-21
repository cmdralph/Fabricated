package io.github.cmdralph.fabricated.forge.chat;

import java.util.concurrent.CompletableFuture;

import net.minecraft.network.chat.ChatDecorator;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.server.level.ServerPlayer;

/**
 * Forge 43's decorator for submitted chat, followed by the server's own ({@link ServerChatDecoration}). 1.19.2's chat
 * handling hands it the chat message itself. One the player signed as the chat preview showed it is Forge's alone to
 * drop or let through, as vanilla decorates it no more.
 */
public record SubmittedChatDecorator(ChatDecorator platform) implements ChatDecorator {
	@Override
	public CompletableFuture<Component> decorate(ServerPlayer sender, Component message) {
		return ServerChatDecoration.then(sender, platform.decorate(sender, message));
	}

	@Override
	public CompletableFuture<PlayerChatMessage> decorate(ServerPlayer sender, PlayerChatMessage message) {
		if (message.signedContent().isDecorated()) return platform.decorate(sender, message);
		return decorate(sender, message.serverContent()).thenApply(decorated -> decorated == null ? null : message.withUnsignedContent(decorated));
	}
}
