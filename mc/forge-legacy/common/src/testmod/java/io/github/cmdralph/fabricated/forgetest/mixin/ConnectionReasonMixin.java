package io.github.cmdralph.fabricated.forgetest.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import io.github.cmdralph.fabricated.forgetest.ForgeTestMod;
import io.netty.channel.ChannelHandlerContext;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;

/**
 * Why a connection closes, in the log: the reason given, and the exception with its stack trace where one closed it.
 * Vanilla shows the client a reason alone and logs the exception at the debug level, which Forge keeps out of its logs, so
 * a run whose client never joins its world can't be read without it (CORPUS-131).
 */
@Mixin(Connection.class)
abstract class ConnectionReasonMixin {
	@Inject(method = "exceptionCaught", at = @At("HEAD"))
	private void fabricatedForgeTest$fault(ChannelHandlerContext context, Throwable fault, CallbackInfo ci) {
		ForgeTestMod.LOGGER.info("A connection's handler threw", fault);
	}

	@Inject(method = "disconnect(Lnet/minecraft/network/chat/Component;)V", at = @At("HEAD"))
	private void fabricatedForgeTest$closed(Component reason, CallbackInfo ci) {
		ForgeTestMod.LOGGER.info("A connection closes: {}", reason.getString());
	}
}
