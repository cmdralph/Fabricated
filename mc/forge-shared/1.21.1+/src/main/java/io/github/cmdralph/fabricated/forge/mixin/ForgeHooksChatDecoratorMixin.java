package io.github.cmdralph.fabricated.forge.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.ForgeHooks;

/**
 * Runs the server's chat decorator on ordinary chat, where Fabric API's {@code ServerMessageDecoratorEvent} runs: Forge's
 * chat handling calls this hook, which posts its chat event, in the place of {@code MinecraftServer.getChatDecorator},
 * which only {@code /say}, {@code /msg} and the like still ask (CHAT-1). The server's decorator takes the message the
 * event leaves, once; a message the event cancelled (null) stays dropped, decorated by nothing. Serves no module: without
 * a mod decorating, the server's decorator is vanilla's, which returns its input.
 */
@Mixin(ForgeHooks.class)
abstract class ForgeHooksChatDecoratorMixin {
	@ModifyReturnValue(method = "onServerChatSubmittedEvent", at = @At("RETURN"))
	private static Component fabricated$thenServerDecorator(Component submitted, ServerPlayer player, Component message) {
		MinecraftServer server = submitted == null ? null : player.level().getServer();
		return server == null ? submitted : server.getChatDecorator().decorate(player, submitted);
	}
}
