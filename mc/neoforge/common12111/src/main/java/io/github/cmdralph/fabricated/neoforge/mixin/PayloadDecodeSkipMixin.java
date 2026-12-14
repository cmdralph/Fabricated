package io.github.cmdralph.fabricated.neoforge.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.network.SkipPacketDecoderException;

/**
 * Lets a payload's codec skip the packet, as on Fabric (NET-16): vanilla ignores a packet whose codec throws
 * {@link SkipPacketDecoderException} and keeps the connection. NeoForge wraps whatever a payload's codec throws in an
 * exception naming the payload, which vanilla doesn't know, so the player was disconnected.
 */
@Mixin(targets = "net.minecraft.network.protocol.common.custom.CustomPacketPayload$1")
abstract class PayloadDecodeSkipMixin {
	@Inject(method = "decode(Lnet/minecraft/network/FriendlyByteBuf;)Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;",
			at = @At(value = "NEW", target = "java/lang/RuntimeException"))
	private void fabricated$skip(CallbackInfoReturnable<?> cir, @Local RuntimeException thrown) {
		if (thrown instanceof SkipPacketDecoderException) throw thrown;
	}
}
