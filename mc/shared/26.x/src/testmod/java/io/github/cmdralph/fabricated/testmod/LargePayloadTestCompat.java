package io.github.cmdralph.fabricated.testmod;

import java.util.function.IntSupplier;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** {@link LargePayloadTest}'s registries under this version's API names, and the size supplier Fabric API has from 26.1. */
final class LargePayloadTestCompat {
	static final boolean SUPPLIERS = true;

	private LargePayloadTestCompat() {
	}

	static PayloadTypeRegistry<FriendlyByteBuf> serverbound() {
		return PayloadTypeRegistry.serverboundConfiguration();
	}

	static PayloadTypeRegistry<FriendlyByteBuf> clientbound() {
		return PayloadTypeRegistry.clientboundConfiguration();
	}

	static <T extends CustomPacketPayload> void registerLarge(PayloadTypeRegistry<FriendlyByteBuf> registry, CustomPacketPayload.Type<T> type, StreamCodec<? super FriendlyByteBuf, T> codec,
			IntSupplier maxPacketSizeSupplier) {
		registry.registerLarge(type, codec, maxPacketSizeSupplier);
	}
}
