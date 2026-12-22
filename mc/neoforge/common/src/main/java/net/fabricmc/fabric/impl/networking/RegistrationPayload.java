package net.fabricmc.fabric.impl.networking;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.network.payload.MinecraftRegisterPayload;
import net.neoforged.neoforge.network.payload.MinecraftUnregisterPayload;

/**
 * Fabric API's payload of the {@code minecraft:register} and {@code minecraft:unregister} packets, which mods build
 * themselves to announce channels (PolyPlus as the client joins; NET-18). These packets are NeoForge's here, whose
 * codecs take its own payloads only, so {@link #toPlatform} exchanges it as a packet is made with it
 * ({@code RegistrationPayloadPacketMixin}; NET-20).
 */
public record RegistrationPayload(Type<RegistrationPayload> id, List<Identifier> channels) implements CustomPacketPayload {
	public static final Type<RegistrationPayload> REGISTER = new Type<>(MinecraftRegisterPayload.TYPE.id());
	public static final Type<RegistrationPayload> UNREGISTER = new Type<>(MinecraftUnregisterPayload.TYPE.id());
	public static final StreamCodec<FriendlyByteBuf, RegistrationPayload> REGISTER_CODEC = MinecraftRegisterPayload.STREAM_CODEC
			.map(payload -> new RegistrationPayload(REGISTER, List.copyOf(payload.newChannels())), payload -> new MinecraftRegisterPayload(payload.ordered()));
	public static final StreamCodec<FriendlyByteBuf, RegistrationPayload> UNREGISTER_CODEC = MinecraftUnregisterPayload.STREAM_CODEC
			.map(payload -> new RegistrationPayload(UNREGISTER, List.copyOf(payload.forgottenChannels())), payload -> new MinecraftUnregisterPayload(payload.ordered()));

	/** The payload to send: NeoForge's own with the same channels, in their order, for one of these; any other as it is. */
	public static CustomPacketPayload toPlatform(CustomPacketPayload payload) {
		if (!(payload instanceof RegistrationPayload registration)) return payload;
		return registration.id.equals(UNREGISTER) ? new MinecraftUnregisterPayload(registration.ordered()) : new MinecraftRegisterPayload(registration.ordered());
	}

	private Set<Identifier> ordered() {
		return new LinkedHashSet<>(channels);
	}

	/** Named {@code id} on 1.21.x and {@code type} on 26.x upstream, as the record's component. */
	@Override
	public Type<RegistrationPayload> type() {
		return id;
	}
}
