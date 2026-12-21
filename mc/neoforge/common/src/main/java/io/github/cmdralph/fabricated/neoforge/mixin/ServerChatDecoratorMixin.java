package io.github.cmdralph.fabricated.neoforge.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;

import io.github.cmdralph.fabricated.neoforge.chat.ServerChatDecoration;
import net.minecraft.network.chat.ChatDecorator;
import net.neoforged.neoforge.common.CommonHooks;

/**
 * Runs the server's chat decorator on ordinary chat, where Fabric API's {@code ServerMessageDecoratorEvent} runs: NeoForge's
 * chat handling asks this hook for the decorator in the place of {@code MinecraftServer.getChatDecorator}, which only
 * {@code /say}, {@code /msg} and the like still ask (CHAT-1; see {@link ServerChatDecoration}). Serves no module: without
 * a mod decorating, the server's decorator is vanilla's, which returns its input.
 */
@Mixin(CommonHooks.class)
abstract class ServerChatDecoratorMixin {
	@ModifyReturnValue(method = "getServerChatSubmittedDecorator", at = @At("RETURN"))
	private static ChatDecorator fabricated$thenServerDecorator(ChatDecorator platform) {
		return ServerChatDecoration.after(platform);
	}
}
