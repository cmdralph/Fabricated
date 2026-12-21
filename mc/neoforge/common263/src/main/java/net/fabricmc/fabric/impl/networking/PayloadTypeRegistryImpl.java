package net.fabricmc.fabric.impl.networking;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import java.util.function.Predicate;

import org.jspecify.annotations.Nullable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.SkipPacketDecoderException;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;

/**
 * Fabricated implementation of Fabric's payload type registry. Fabric mods register their payload types here,
 * mostly during initialisation; Fabricated hands every type registered by then to NeoForge's payload registrar
 * ({@code RegisterPayloadHandlersEvent}), and each one registered later, which upstream accepts too, to whoever
 * {@link #lock} names (NET-3). NeoForge splits large payloads itself, up to its own limit; the size given to
 * {@code registerLarge} is enforced as a payload is decoded ({@link PayloadSizeLimit}, NET-17), before the decode
 * predicate is asked. A type registered with a decode predicate is handed over with a codec that skips a packet decoded
 * where the predicate fails, as upstream's registry does (it throws {@code SkipPacketDecoderException}, which the packet
 * decoder takes as "ignore this packet").
 *
 * @param <B> buffer type of the phase
 */
public final class PayloadTypeRegistryImpl<B extends FriendlyByteBuf> implements PayloadTypeRegistry<B> {
	public static final PayloadTypeRegistryImpl<FriendlyByteBuf> SERVERBOUND_CONFIGURATION = new PayloadTypeRegistryImpl<>("serverbound configuration", PacketFlow.SERVERBOUND);
	public static final PayloadTypeRegistryImpl<FriendlyByteBuf> CLIENTBOUND_CONFIGURATION = new PayloadTypeRegistryImpl<>("clientbound configuration", PacketFlow.CLIENTBOUND);
	public static final PayloadTypeRegistryImpl<RegistryFriendlyByteBuf> SERVERBOUND_PLAY = new PayloadTypeRegistryImpl<>("serverbound play", PacketFlow.SERVERBOUND);
	public static final PayloadTypeRegistryImpl<RegistryFriendlyByteBuf> CLIENTBOUND_PLAY = new PayloadTypeRegistryImpl<>("clientbound play", PacketFlow.CLIENTBOUND);

	private final String description;
	private final PacketFlow flow;
	private final Map<Identifier, CustomPacketPayload.TypeAndCodec<? super B, ? extends CustomPacketPayload>> types = new LinkedHashMap<>();
	/** Told the id of each type registered once locked. */
	private @Nullable Consumer<Identifier> late;
	/** Everything registered, once locked: lookups (on every payload sent) then take no lock. */
	private volatile @Nullable Map<Identifier, CustomPacketPayload.TypeAndCodec<? super B, ? extends CustomPacketPayload>> frozen;

	private PayloadTypeRegistryImpl(String description, PacketFlow flow) {
		this.description = description;
		this.flow = flow;
	}

	@Override
	public <T extends CustomPacketPayload> CustomPacketPayload.TypeAndCodec<? super B, T> register(CustomPacketPayload.Type<T> type, StreamCodec<? super B, T> codec) {
		return store(type, codec, null, null);
	}

	@Override
	public <T extends CustomPacketPayload> CustomPacketPayload.TypeAndCodec<? super B, T> register(CustomPacketPayload.Type<T> type, StreamCodec<? super B, T> codec, Predicate<PacketContext> decodePredicate) {
		Objects.requireNonNull(decodePredicate, "decodePredicate");
		return store(type, codec, decodePredicate, null);
	}

	@Override
	public <T extends CustomPacketPayload> CustomPacketPayload.TypeAndCodec<? super B, T> registerLarge(CustomPacketPayload.Type<T> type, StreamCodec<? super B, T> codec, int maxPacketSize) {
		Objects.requireNonNull(type, "Type cannot be null");
		return store(type, codec, null, PayloadSizeLimit.of(type.id(), maxPacketSize, this.flow));
	}

	@Override
	public <T extends CustomPacketPayload> CustomPacketPayload.TypeAndCodec<? super B, T> registerLarge(CustomPacketPayload.Type<T> type, StreamCodec<? super B, T> codec, int maxPacketSize, Predicate<PacketContext> decodePredicate) {
		Objects.requireNonNull(type, "Type cannot be null");
		Objects.requireNonNull(decodePredicate, "decodePredicate");
		return store(type, codec, decodePredicate, PayloadSizeLimit.of(type.id(), maxPacketSize, this.flow));
	}

	@Override
	public <T extends CustomPacketPayload> CustomPacketPayload.TypeAndCodec<? super B, T> registerLarge(CustomPacketPayload.Type<T> type, StreamCodec<? super B, T> codec, IntSupplier maxPacketSizeSupplier) {
		Objects.requireNonNull(type, "Type cannot be null");
		return store(type, codec, null, PayloadSizeLimit.of(type.id(), maxPacketSizeSupplier, this.flow));
	}

	@Override
	public <T extends CustomPacketPayload> CustomPacketPayload.TypeAndCodec<? super B, T> registerLarge(CustomPacketPayload.Type<T> type, StreamCodec<? super B, T> codec, IntSupplier maxPacketSizeSupplier, Predicate<PacketContext> decodePredicate) {
		Objects.requireNonNull(type, "Type cannot be null");
		Objects.requireNonNull(decodePredicate, "decodePredicate");
		return store(type, codec, decodePredicate, PayloadSizeLimit.of(type.id(), maxPacketSizeSupplier, this.flow));
	}

	/**
	 * Registers the type; the caller gets it with the codec it gave, and what NeoForge's registrar is handed
	 * ({@link #get}, {@link #lock}) has that codec refuse a payload over {@code limit} and check {@code decodePredicate},
	 * if there are any.
	 */
	private <T extends CustomPacketPayload> CustomPacketPayload.TypeAndCodec<? super B, T> store(CustomPacketPayload.Type<T> type, StreamCodec<? super B, T> codec, @Nullable Predicate<PacketContext> decodePredicate,
			@Nullable PayloadSizeLimit limit) {
		Objects.requireNonNull(type, "Type cannot be null");
		Objects.requireNonNull(codec, "Codec cannot be null");
		CustomPacketPayload.TypeAndCodec<B, T> typeAndCodec;
		CustomPacketPayload.TypeAndCodec<B, T> handedOver;
		Consumer<Identifier> late;
		synchronized (this.types) {
			if (this.types.containsKey(type.id())) {
				throw new IllegalArgumentException("Packet type " + type.id() + " is already registered (" + this.description + ")");
			}
			@SuppressWarnings("unchecked") // StreamCodec<? super B, T> reads and writes any B
			StreamCodec<B, T> exact = (StreamCodec<B, T>) codec;
			typeAndCodec = new CustomPacketPayload.TypeAndCodec<>(type, exact);
			StreamCodec<B, T> decoding = decodePredicate == null ? exact : checkingDecode(type, exact, decodePredicate);
			handedOver = decodePredicate == null && limit == null ? typeAndCodec
					: new CustomPacketPayload.TypeAndCodec<>(type, limit == null ? decoding : limit.decodingWithin(decoding));
			this.types.put(type.id(), handedOver);
			if (this.frozen != null) this.frozen = Map.copyOf(this.types);
			late = this.late;
		}
		if (late != null) late.accept(type.id());
		return typeAndCodec;
	}

	/** {@code codec}, which skips a packet it is to decode where {@code allowed} fails for the connection's context. */
	private static <B extends FriendlyByteBuf, T extends CustomPacketPayload> StreamCodec<B, T> checkingDecode(CustomPacketPayload.Type<T> type, StreamCodec<B, T> codec, Predicate<PacketContext> allowed) {
		return new StreamCodec<>() {
			@Override
			public T decode(B buf) {
				if (!allowed.test(PacketContext.orElseThrow())) {
					throw new SkipPacketDecoderException("Packet '" + type.id() + "' isn't allowed to be decoded in current context!");
				}
				return codec.decode(buf);
			}

			@Override
			public void encode(B buf, T value) {
				codec.encode(buf, value);
			}
		};
	}

	public CustomPacketPayload.@Nullable TypeAndCodec<? super B, ? extends CustomPacketPayload> get(Identifier id) {
		Map<Identifier, CustomPacketPayload.TypeAndCodec<? super B, ? extends CustomPacketPayload>> registered = this.frozen;
		if (registered != null) return registered.get(id);
		synchronized (this.types) {
			return this.types.get(id);
		}
	}

	/**
	 * Returns everything registered, in registration order; {@code late} is told the id of each type registered from
	 * then on.
	 */
	public Collection<CustomPacketPayload.TypeAndCodec<? super B, ? extends CustomPacketPayload>> lock(Consumer<Identifier> late) {
		synchronized (this.types) {
			this.late = late;
			this.frozen = Map.copyOf(this.types);
			return List.copyOf(this.types.values());
		}
	}

	/** Ids registered so far. */
	public java.util.Set<Identifier> ids() {
		Map<Identifier, CustomPacketPayload.TypeAndCodec<? super B, ? extends CustomPacketPayload>> registered = this.frozen;
		if (registered != null) return registered.keySet();
		synchronized (this.types) {
			return java.util.Set.copyOf(this.types.keySet());
		}
	}
}
