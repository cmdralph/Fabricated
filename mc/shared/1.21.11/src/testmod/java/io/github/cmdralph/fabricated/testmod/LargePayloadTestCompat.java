package io.github.cmdralph.fabricated.testmod;

import java.util.function.IntSupplier;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** {@link LargePayloadTest}'s registries under this version's API names; Fabric API 0.141 has no size supplier. */
final class LargePayloadTestCompat {
	static final boolean SUPPLIERS = false;

	private LargePayloadTestCompat() {
	}

	static PayloadTypeRegistry<FriendlyByteBuf> serverbound() {
		return PayloadTypeRegistry.configurationC2S();
	}

	static PayloadTypeRegistry<FriendlyByteBuf> clientbound() {
		return PayloadTypeRegistry.configurationS2C();
	}

	static <T extends CustomPacketPayload> void registerLarge(PayloadTypeRegistry<FriendlyByteBuf> registry, CustomPacketPayload.Type<T> type, StreamCodec<? super FriendlyByteBuf, T> codec,
			IntSupplier maxPacketSizeSupplier) {
		throw new UnsupportedOperationException("registerLarge has no size supplier in this version");
	}
}
