package io.github.cmdralph.fabricated.forge.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;

import io.github.cmdralph.fabricated.forge.chat.ServerChatDecoration;
import net.minecraft.network.chat.ChatDecorator;
import net.minecraftforge.common.ForgeHooks;

/**
 * Runs the server's chat decorator on ordinary chat, where Fabric API's {@code ServerMessageDecoratorEvent} runs, after
 * the decorator Forge's chat handling asks for in its place (CHAT-1; see {@link ServerChatDecoration}). Serves no module:
 * without a mod decorating, the server's decorator is vanilla's, which returns its input.
 */
@Mixin(value = ForgeHooks.class, remap = false)
abstract class ForgeHooksChatDecoratorMixin {
	@ModifyReturnValue(method = "getServerChatSubmittedDecorator", at = @At("RETURN"))
	private static ChatDecorator fabricated$thenServerDecorator(ChatDecorator platform) {
		return (sender, message) -> ServerChatDecoration.then(sender, platform.decorate(sender, message));
	}
}
