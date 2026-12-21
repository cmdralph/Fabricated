package io.github.cmdralph.fabricated.neoforge.mixin;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import net.fabricmc.fabric.impl.networking.PayloadRefusedException;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.filters.GenericPacketSplitter;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.payload.SplitPacketPayload;

/**
 * NeoForge's packet splitter decodes a packet it has joined from parts in a payload handler, on the main thread, where a
 * failure is only logged. A Fabric payload over the largest size its mod allows disconnects its sender there too, as
 * vanilla's decoder does for one sent whole (NET-17), with NeoForge's message for a packet over its own limit. Any other
 * failure stays NeoForge's.
 */
@Mixin(GenericPacketSplitter.class)
abstract class GenericPacketSplitterLimitMixin {
	@Unique
	private static final Logger fabricated$LOGGER = LoggerFactory.getLogger("Fabricated");

	/** The splitter's payload handler, whose signature is NeoForge's {@code IPayloadHandler}'s. */
	@WrapMethod(method = "handle")
	private static void fabricated$disconnectOverLimit(SplitPacketPayload payload, IPayloadContext context, Operation<Void> original) {
		try {
			original.call(payload, context);
		} catch (RuntimeException e) {
			PayloadRefusedException refused = PayloadRefusedException.in(e);
			if (refused == null) throw e;
			fabricated$LOGGER.warn("Disconnecting the sender of a payload joined from parts: {}", refused.getMessage(), refused.getCause());
			context.disconnect(Component.translatableWithFallback("neoforge.network.packet_splitter.too_big", "The packet is too large"));
		}
	}
}
