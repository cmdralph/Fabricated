package io.github.cmdralph.fabricated.testmod;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.embedded.EmbeddedChannel;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.UnconfiguredPipelineHandler;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.configuration.ConfigurationProtocols;
import net.minecraft.network.protocol.configuration.ServerConfigurationPacketListener;
import net.minecraft.resources.Identifier;

/**
 * CI test mod part for {@code PayloadTypeRegistry.register} with a decode predicate (NET-16): the predicate is asked with
 * the receiving connection's context, a payload it refuses isn't decoded and leaves the connection open, and one it
 * allows arrives. A payload type registered with a size and a predicate (NET-17) is under its size as a type with a predicate
 * only is. Over it, a payload is refused before the predicate is asked, as upstream's packet merger refuses it before it decodes
 * any of it; a payload that arrives whole only where the platform refuses that ({@link TestPlatform#REFUSES_WHOLE_OVER_SIZE}).
 */
public final class DecodePredicateTest implements ModInitializer {
	private static final String MODULE = "fabric-networking-api-v1";
	private static final CustomPacketPayload.Type<Number> TYPE = new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("fabricated_testmod", "decode_predicate"));
	/** Packets decoded. */
	private static int decoded;
	/** The connections the predicate was asked for, and its answer. */
	private static final List<Connection> ASKED = new ArrayList<>();
	private static boolean allowed;
	private static final CustomPacketPayload.Type<Big> LARGE_TYPE = new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("fabricated_testmod", "decode_predicate_large"));
	private static final int LARGE_LIMIT = 100_000;
	/** The same for the type registered with a size: the predicate's questions, its answer, and the payloads decoded. */
	private static int largeAsked;
	private static boolean largeAllowed;
	private static int largeDecoded;

	private record Number(int value) implements CustomPacketPayload {
		@Override
		public Type<Number> type() {
			return TYPE;
		}
	}

	private record Big(byte[] data) implements CustomPacketPayload {
		@Override
		public Type<Big> type() {
			return LARGE_TYPE;
		}
	}

	private static final StreamCodec<FriendlyByteBuf, Big> LARGE_CODEC = StreamCodec.of(
			(buf, payload) -> buf.writeBytes(payload.data()),
			buf -> {
				largeDecoded++;
				byte[] data = new byte[buf.readableBytes()];
				buf.readBytes(data);
				return new Big(data);
			});

	private static final StreamCodec<FriendlyByteBuf, Number> CODEC = StreamCodec.of(
			(buf, payload) -> ByteBufCodecs.VAR_INT.encode(buf, payload.value()),
			buf -> {
				decoded++;
				return new Number(ByteBufCodecs.VAR_INT.decode(buf));
			});

	@Override
	public void onInitialize() {
		if (!FabricLoader.getInstance().isModLoaded(MODULE)) return;
		PayloadTypeRegistry.serverboundConfiguration().register(TYPE, CODEC, context -> {
			ASKED.add(context.orElseThrow(PacketContext.CONNECTION));
			return allowed;
		});
		PayloadTypeRegistry.serverboundConfiguration().registerLarge(LARGE_TYPE, LARGE_CODEC, LARGE_LIMIT, context -> {
			largeAsked++;
			return largeAllowed;
		});
		ServerLifecycleEvents.SERVER_STARTED.register(server -> TestMod.report("payload decode predicate", check(), MODULE, Map.of()));
	}

	private static List<String> check() {
		List<String> failed = new ArrayList<>();
		List<ServerboundCustomPayloadPacket> received = new ArrayList<>();
		Connection connection = new Connection(PacketFlow.SERVERBOUND);
		// The pipeline as the game sets it up: Fabric API gives the decoder its connection as the protocol is set.
		EmbeddedChannel channel = new EmbeddedChannel(new ChannelInitializer<>() {
			@Override
			protected void initChannel(Channel ch) {
				ch.pipeline().addLast("decoder", new UnconfiguredPipelineHandler.Inbound()).addLast("packet_handler", connection);
			}
		});
		try {
			connection.setupInboundProtocol(ConfigurationProtocols.SERVERBOUND, listener(received));
			receive(channel, 1, false);
			if (!ASKED.equals(List.of(connection))) failed.add("the predicate is asked " + ASKED.size() + " time(s), or for another connection");
			if (decoded != 0 || !received.isEmpty()) failed.add("a refused payload is decoded");
			if (!channel.isOpen()) {
				failed.add("a refused payload closes the connection");
				return failed;
			}
			receive(channel, 2, true);
			if (decoded != 1 || received.size() != 1 || !received.getFirst().payload().equals(new Number(2))) {
				failed.add("an allowed payload doesn't arrive: " + received);
			}
			checkLarge(failed);
		} catch (RuntimeException e) {
			TestMod.LOGGER.error("FABRICATED-TEST payload decode predicate", e);
			failed.add(e.toString());
		} finally {
			channel.close();
		}
		return failed;
	}

	/**
	 * What the type registered with a size and a predicate does: under its size, a payload the predicate allows arrives and one
	 * it refuses is skipped, the connection open; over it, where the platform refuses a whole payload for its size, it is
	 * refused, the connection closed, before the predicate is asked or the codec runs, whatever the predicate would answer.
	 */
	private static void checkLarge(List<String> failed) {
		largeCase(failed, "a payload of the size the predicate allows", LargePayloadTest.largest(LARGE_TYPE, LARGE_LIMIT), true, 1, 1, true, true);
		largeCase(failed, "a payload of the size the predicate refuses", LARGE_LIMIT, false, 1, 0, false, true);
		if (!TestPlatform.REFUSES_WHOLE_OVER_SIZE) return;
		largeCase(failed, "a payload over the size the predicate allows", LargePayloadTest.largest(LARGE_TYPE, LARGE_LIMIT) + 1, true, 0, 0, false, false);
		largeCase(failed, "a payload over the size the predicate refuses", LargePayloadTest.largest(LARGE_TYPE, LARGE_LIMIT) + 1, false, 0, 0, false, false);
	}

	private static void largeCase(List<String> failed, String what, int size, boolean allow, int asked, int decoded, boolean arrives, boolean open) {
		largeAsked = 0;
		largeDecoded = 0;
		largeAllowed = allow;
		List<ServerboundCustomPayloadPacket> received = new ArrayList<>();
		Connection connection = new Connection(PacketFlow.SERVERBOUND);
		EmbeddedChannel channel = new EmbeddedChannel(new ChannelInitializer<>() {
			@Override
			protected void initChannel(Channel ch) {
				ch.pipeline().addLast("decoder", new UnconfiguredPipelineHandler.Inbound()).addLast("packet_handler", connection);
			}
		});
		try {
			connection.setupInboundProtocol(ConfigurationProtocols.SERVERBOUND, listener(received));
			ByteBuf bytes = Unpooled.buffer();
			ConfigurationProtocols.SERVERBOUND.codec().encode(bytes, new ServerboundCustomPayloadPacket(new Big(new byte[size])));
			channel.writeInbound(bytes);
			if (largeAsked != asked) failed.add(what + ": the predicate is asked " + largeAsked + " time(s), not " + asked);
			if (largeDecoded != decoded) failed.add(what + ": the codec decodes " + largeDecoded + " payload(s), not " + decoded);
			if ((received.size() == 1) != arrives) failed.add(what + (arrives ? " doesn't arrive" : " arrives"));
			if (channel.isOpen() != open) failed.add(what + (open ? " closes the connection" : " leaves the connection open"));
		} catch (RuntimeException e) {
			failed.add(what + ": " + e);
		} finally {
			channel.close();
		}
	}

	/** A listener of the configuration phase that keeps the payloads it is handed, its other answers the interface's own. */
	private static ServerConfigurationPacketListener listener(List<ServerboundCustomPayloadPacket> received) {
		return (ServerConfigurationPacketListener) Proxy.newProxyInstance(DecodePredicateTest.class.getClassLoader(),
				new Class<?>[] {ServerConfigurationPacketListener.class}, (proxy, method, args) -> {
					if (method.isDefault()) return InvocationHandler.invokeDefault(proxy, method, args);
					if (args != null && args[0] instanceof ServerboundCustomPayloadPacket packet) received.add(packet);
					return method.getReturnType() == boolean.class ? true : null;
				});
	}

	/** Has the channel receive a payload as a client sends it. */
	private static void receive(EmbeddedChannel channel, int value, boolean allow) {
		allowed = allow;
		ByteBuf bytes = Unpooled.buffer();
		ConfigurationProtocols.SERVERBOUND.codec().encode(bytes, new ServerboundCustomPayloadPacket(new Number(value)));
		channel.writeInbound(bytes);
	}
}
