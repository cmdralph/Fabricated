package io.github.cmdralph.fabricated.testmod;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.embedded.EmbeddedChannel;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.UnconfiguredPipelineHandler;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.configuration.ClientConfigurationPacketListener;
import net.minecraft.network.protocol.configuration.ConfigurationProtocols;
import net.minecraft.network.protocol.configuration.ServerConfigurationPacketListener;
import net.minecraft.resources.Identifier;

/**
 * CI test mod part for the largest size a mod gives {@code PayloadTypeRegistry.registerLarge} (NET-17): a negative size is
 * refused at registration, and a payload over the size is refused as the connection decodes it, before the payload's codec
 * reads any of it, where NeoForge's own limit (its packet splitter's, 128 MB) would let it through. A payload up to the
 * size and one of a type registered without a size arrive; one over a size too small to be kept arrives up to what one
 * packet may be, as upstream's. The size is also asked of a supplier, once, when the first large payload is decoded. Payloads go through the game's decoder
 * of a configuration connection, as a client sends them.
 */
public final class LargePayloadTest implements ModInitializer {
	private static final String MODULE = "fabric-networking-api-v1";
	static final int LIMIT = 100_000;
	/** A client's limit above vanilla's for a payload to a client (1 MiB), which a server's is not. */
	private static final int CLIENT_LIMIT = 2_000_000;
	/** Payloads whose codec ran to decode, by type. */
	static final Map<Identifier, AtomicInteger> DECODED = new java.util.concurrent.ConcurrentHashMap<>();

	static final CustomPacketPayload.Type<Blob> LIMITED = type("limited");
	static final CustomPacketPayload.Type<Blob> SMALL = type("small_limit");
	static final CustomPacketPayload.Type<Blob> PLAIN = type("unlimited");
	private static final CustomPacketPayload.Type<Blob> NEGATIVE = type("negative_limit");
	private static final CustomPacketPayload.Type<Blob> ZERO = type("zero_limit");
	private static final CustomPacketPayload.Type<Blob> CLIENT_LIMITED = type("client_limited");
	private static final CustomPacketPayload.Type<Blob> CLIENT_SMALL = type("client_small_limit");
	private static final CustomPacketPayload.Type<Blob> SUPPLIED = type("supplied");
	private static final CustomPacketPayload.Type<Blob> SUPPLIED_NEGATIVE = type("supplied_negative");
	private static final CustomPacketPayload.Type<Blob> SUPPLIED_THROWING = type("supplied_throwing");
	private static final CustomPacketPayload.Type<Blob> SUPPLIED_NULL = type("supplied_null");
	/** How often the suppliers were asked. */
	private static final AtomicInteger SUPPLIED_ASKED = new AtomicInteger();
	private static final AtomicInteger SUPPLIED_NEGATIVE_ASKED = new AtomicInteger();
	private static final AtomicInteger SUPPLIED_THROWING_ASKED = new AtomicInteger();
	/**
	 * What Forgified Fabric API answers for each payload that is to be refused and each supplier: its payload registry keeps
	 * a size and nothing of its reads one ({@code PayloadTypeRegistryImpl}), so every payload arrives (PROVIDER-24).
	 */
	private static final Map<String, String> PROVIDERS_ANSWERS = new HashMap<>();
	private static final String SIZE_UNREAD = "its payload registry keeps the size a mod gives and reads it nowhere";
	/** Registered, or why not. */
	private static final List<String> REGISTRATION = new ArrayList<>();

	/** A payload of any size whose codec reads everything the packet has, as a mod's that allocates from it does. */
	record Blob(CustomPacketPayload.Type<Blob> type, byte[] data) implements CustomPacketPayload {
	}

	private static CustomPacketPayload.Type<Blob> type(String path) {
		return new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("fabricated_testmod", "large_" + path));
	}

	private static StreamCodec<FriendlyByteBuf, Blob> codec(CustomPacketPayload.Type<Blob> type) {
		DECODED.put(type.id(), new AtomicInteger());
		return StreamCodec.of(
				(buf, blob) -> buf.writeBytes(blob.data()),
				buf -> {
					DECODED.get(type.id()).incrementAndGet();
					byte[] data = new byte[buf.readableBytes()];
					buf.readBytes(data);
					return new Blob(type, data);
				});
	}

	@Override
	public void onInitialize() {
		if (!FabricLoader.getInstance().isModLoaded(MODULE)) return;
		PayloadTypeRegistry<FriendlyByteBuf> serverbound = LargePayloadTestCompat.serverbound();
		PayloadTypeRegistry<FriendlyByteBuf> clientbound = LargePayloadTestCompat.clientbound();
		serverbound.registerLarge(LIMITED, codec(LIMITED), LIMIT);
		serverbound.registerLarge(SMALL, codec(SMALL), 100);
		serverbound.registerLarge(ZERO, codec(ZERO), 0);
		clientbound.registerLarge(CLIENT_LIMITED, codec(CLIENT_LIMITED), CLIENT_LIMIT);
		clientbound.registerLarge(CLIENT_SMALL, codec(CLIENT_SMALL), LIMIT);
		// A refused size registers nothing: the type registers as any other after it.
		try {
			serverbound.registerLarge(NEGATIVE, codec(NEGATIVE), -1);
			REGISTRATION.add("a negative size is accepted");
		} catch (IllegalArgumentException expected) {
			// as upstream's
			serverbound.register(NEGATIVE, codec(NEGATIVE));
		}
		serverbound.register(PLAIN, codec(PLAIN));
		if (LargePayloadTestCompat.SUPPLIERS) {
			LargePayloadTestCompat.registerLarge(serverbound, SUPPLIED, codec(SUPPLIED), () -> {
				SUPPLIED_ASKED.incrementAndGet();
				return LIMIT;
			});
			LargePayloadTestCompat.registerLarge(serverbound, SUPPLIED_NEGATIVE, codec(SUPPLIED_NEGATIVE), () -> {
				SUPPLIED_NEGATIVE_ASKED.incrementAndGet();
				return -5;
			});
			LargePayloadTestCompat.registerLarge(serverbound, SUPPLIED_THROWING, codec(SUPPLIED_THROWING), () -> {
				SUPPLIED_THROWING_ASKED.incrementAndGet();
				throw new IllegalStateException("not configured");
			});
			try {
				LargePayloadTestCompat.registerLarge(serverbound, SUPPLIED_NULL, codec(SUPPLIED_NULL), null);
				REGISTRATION.add("a null supplier is accepted");
			} catch (NullPointerException expected) {
				// as upstream's
			}
			if (SUPPLIED_ASKED.get() + SUPPLIED_NEGATIVE_ASKED.get() + SUPPLIED_THROWING_ASKED.get() != 0) REGISTRATION.add("a supplier is asked at registration");
		}
		ServerLifecycleEvents.SERVER_STARTED.register(server -> TestMod.report("large payload limit", check(), MODULE, PROVIDERS_ANSWERS));
	}

	/**
	 * The most bytes upstream lets a payload of the type have: its limit is for the whole packet, the size and
	 * {@code 1 + 3 * length + 10} bytes for an identifier of ASCII letters shorter than 43, of which the packet's type, the
	 * identifier's length and the identifier take {@code 2 + length}.
	 */
	static int largest(CustomPacketPayload.Type<?> type, int size) {
		return size + 2 * type.id().toString().length() + 9;
	}

	private static List<String> check() {
		List<String> failed = new ArrayList<>(REGISTRATION);
		try {
			expect(failed, "a payload of the size", true, LIMITED, LIMIT, true);
			expect(failed, "the largest payload upstream takes", true, LIMITED, largest(LIMITED, LIMIT), true);
			expect(failed, "a payload one byte larger", true, LIMITED, largest(LIMITED, LIMIT) + 1, false);
			expect(failed, "a payload far over the size", true, LIMITED, 3_000_000, false);
			expect(failed, "an empty payload", true, LIMITED, 0, true);
			// Upstream lets a payload of a size too small to be kept be as large as one packet, and refuses it in parts.
			expect(failed, "a payload over a size too small to be kept", true, SMALL, 20_000, true);
			expect(failed, "a payload of a size too small to be kept, over what one packet may be", true, SMALL, 9_000_000, false);
			expect(failed, "a payload over a size of 0", true, ZERO, 10, true);
			expect(failed, "a payload of a type registered after a refused size", true, NEGATIVE, 200_000, true);
			expect(failed, "a payload of a type registered without a size", true, PLAIN, 3_000_000, true);
			// A payload to a client is split from 1 MiB, not from 32 KiB.
			expect(failed, "a payload to a client under the size", false, CLIENT_LIMITED, largest(CLIENT_LIMITED, CLIENT_LIMIT), true);
			expect(failed, "a payload to a client over the size", false, CLIENT_LIMITED, largest(CLIENT_LIMITED, CLIENT_LIMIT) + 1, false);
			expect(failed, "a payload to a client over a size too small to be kept", false, CLIENT_SMALL, 3 * LIMIT, true);
			expect(failed, "a payload to a client of a size too small to be kept, over what one packet may be", false, CLIENT_SMALL, 9_000_000, false);
			if (LargePayloadTestCompat.SUPPLIERS) {
				// Upstream asks for the size of a payload sent in parts, not of one that fits an ordinary packet.
				expect(failed, "a small payload of a type with a supplied size", true, SUPPLIED, 10, true);
				expect(failed, "a small payload of a type whose supplier is negative", true, SUPPLIED_NEGATIVE, 10, true);
				expect(failed, "a small payload of a type whose supplier throws", true, SUPPLIED_THROWING, 10, true);
				if (SUPPLIED_ASKED.get() + SUPPLIED_NEGATIVE_ASKED.get() + SUPPLIED_THROWING_ASKED.get() != 0) failed.add("a supplier is asked for a small payload");
				expect(failed, "a payload under a supplied size", true, SUPPLIED, largest(SUPPLIED, LIMIT), true);
				expect(failed, "a payload over a supplied size", true, SUPPLIED, largest(SUPPLIED, LIMIT) + 1, false);
				expect(failed, "a payload far over a supplied size", true, SUPPLIED, 3_000_000, false);
				asked(failed, "a supplier", SUPPLIED_ASKED, 1);
				// A supplier that gives no size refuses a large payload, each time, undecoded.
				expect(failed, "a payload of a type whose supplier is negative", true, SUPPLIED_NEGATIVE, LIMIT, false);
				expect(failed, "a second payload of a type whose supplier is negative", true, SUPPLIED_NEGATIVE, LIMIT, false);
				asked(failed, "a negative supplier", SUPPLIED_NEGATIVE_ASKED, 2);
				expect(failed, "a payload of a type whose supplier throws", true, SUPPLIED_THROWING, LIMIT, false);
				expect(failed, "a second payload of a type whose supplier throws", true, SUPPLIED_THROWING, LIMIT, false);
				asked(failed, "a throwing supplier", SUPPLIED_THROWING_ASKED, 2);
			}
		} catch (RuntimeException e) {
			TestMod.LOGGER.error("FABRICATED-TEST large payload limit", e);
			failed.add(e.toString());
		}
		return failed;
	}

	/** Checks how often a supplier was asked: once for each large payload until it gives a size. */
	private static void asked(List<String> failed, String supplier, AtomicInteger asked, int times) {
		PROVIDERS_ANSWERS.put(supplier + " is asked 0 times, not " + times, SIZE_UNREAD);
		if (asked.get() != times) failed.add(supplier + " is asked " + asked.get() + " times, not " + times);
	}

	/**
	 * Has a connection decode a payload and checks what came of it: it arrives with its data, its codec run once and the
	 * connection open, or it is refused, its codec not run and the connection closed.
	 */
	private static void expect(List<String> failed, String what, boolean serverbound, CustomPacketPayload.Type<Blob> type, int size, boolean arrives) {
		int before = DECODED.get(type.id()).get();
		List<CustomPacketPayload> received = new ArrayList<>();
		Connection connection = new Connection(serverbound ? PacketFlow.SERVERBOUND : PacketFlow.CLIENTBOUND);
		// The pipeline as the game sets it up.
		EmbeddedChannel channel = new EmbeddedChannel(new ChannelInitializer<>() {
			@Override
			protected void initChannel(Channel ch) {
				ch.pipeline().addLast("decoder", new UnconfiguredPipelineHandler.Inbound()).addLast("packet_handler", connection);
			}
		});
		try {
			ByteBuf bytes = Unpooled.buffer();
			Blob blob = new Blob(type, new byte[size]);
			if (serverbound) {
				connection.setupInboundProtocol(ConfigurationProtocols.SERVERBOUND, listener(ServerConfigurationPacketListener.class, received));
				ConfigurationProtocols.SERVERBOUND.codec().encode(bytes, new ServerboundCustomPayloadPacket(blob));
			} else {
				connection.setupInboundProtocol(ConfigurationProtocols.CLIENTBOUND, listener(ClientConfigurationPacketListener.class, received));
				ConfigurationProtocols.CLIENTBOUND.codec().encode(bytes, new ClientboundCustomPayloadPacket(blob));
			}
			try {
				channel.writeInbound(bytes);
			} catch (RuntimeException e) {
				// The connection answers a refusal itself; one it doesn't is the failure to see.
				if (arrives) throw e;
			}
			int decoded = DECODED.get(type.id()).get() - before;
			if (arrives) {
				if (decoded != 1 || received.size() != 1 || !(received.getFirst() instanceof Blob got) || got.data().length != size) {
					failed.add(what + " doesn't arrive (decoded " + decoded + " time(s), received " + received.size() + ")");
				} else if (!channel.isOpen()) {
					failed.add(what + " closes the connection");
				}
			} else {
				String[] unrefused = {what + " is decoded by its codec", what + " arrives", what + " leaves the connection open"};
				for (String how : unrefused) PROVIDERS_ANSWERS.put(how, SIZE_UNREAD);
				if (decoded != 0) failed.add(unrefused[0]);
				if (!received.isEmpty()) failed.add(unrefused[1]);
				if (channel.isOpen()) failed.add(unrefused[2]);
			}
		} finally {
			channel.close();
		}
	}

	/** A listener of a configuration phase that keeps the payloads it is handed, its other answers the interface's own. */
	static <L> L listener(Class<L> type, List<CustomPacketPayload> received) {
		return type.cast(Proxy.newProxyInstance(LargePayloadTest.class.getClassLoader(), new Class<?>[] {type}, (proxy, method, args) -> {
			if (method.isDefault()) return InvocationHandler.invokeDefault(proxy, method, args);
			if (args != null && args[0] instanceof ServerboundCustomPayloadPacket packet) received.add(packet.payload());
			if (args != null && args[0] instanceof ClientboundCustomPayloadPacket packet) received.add(packet.payload());
			return method.getReturnType() == boolean.class ? true : null;
		}));
	}
}
