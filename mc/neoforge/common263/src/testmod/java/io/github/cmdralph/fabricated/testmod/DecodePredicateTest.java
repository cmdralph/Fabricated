package io.github.cmdralph.fabricated.testmod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.PacketDecoder;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.configuration.ConfigurationProtocols;
import net.minecraft.resources.Identifier;

/**
 * CI test mod part for {@code PayloadTypeRegistry.register} with a decode predicate (NET-16): the predicate is asked with
 * the receiving connection's context, a payload it refuses isn't decoded and leaves the connection open, and one it
 * allows arrives.
 */
public final class DecodePredicateTest implements ModInitializer {
	private static final String MODULE = "fabric-networking-api-v1";
	private static final CustomPacketPayload.Type<Number> TYPE = new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("fabricated_testmod", "decode_predicate"));
	/** Packets decoded. */
	private static int decoded;
	/** The connections the predicate was asked for, and its answer. */
	private static final List<Connection> ASKED = new ArrayList<>();
	private static boolean allowed;

	private record Number(int value) implements CustomPacketPayload {
		@Override
		public Type<Number> type() {
			return TYPE;
		}
	}

	private static final StreamCodec<FriendlyByteBuf, Number> CODEC = StreamCodec.of(
			(buf, payload) -> ByteBufCodecs.VAR_INT.encode(buf, payload.value()),
			buf -> {
				decoded++;
				return new Number(ByteBufCodecs.VAR_INT.decode(buf));
			});

	@Override
	public void onInitialize() {
		PayloadTypeRegistry.serverboundConfiguration().register(TYPE, CODEC, context -> {
			ASKED.add(context.orElseThrow(PacketContext.CONNECTION));
			return allowed;
		});
		ServerLifecycleEvents.SERVER_STARTED.register(server -> TestMod.report("payload decode predicate", check(), MODULE, Map.of()));
	}

	private static List<String> check() {
		List<String> failed = new ArrayList<>();
		List<Object> received = new ArrayList<>();
		Connection connection = new Connection(PacketFlow.SERVERBOUND);
		EmbeddedChannel channel = new EmbeddedChannel(new PacketDecoder<>(ConfigurationProtocols.SERVERBOUND), new ChannelInboundHandlerAdapter() {
			@Override
			public void channelRead(ChannelHandlerContext ctx, Object message) {
				received.add(message);
			}
		}, connection);
		try {
			receive(channel, 1, false);
			if (!ASKED.equals(List.of(connection))) failed.add("the predicate is asked " + ASKED.size() + " time(s), or for another connection");
			if (decoded != 0 || !received.isEmpty()) failed.add("a refused payload is decoded");
			if (!channel.isOpen()) {
				failed.add("a refused payload closes the connection");
				return failed;
			}
			receive(channel, 2, true);
			if (decoded != 1 || !(received.size() == 1 && received.getFirst() instanceof ServerboundCustomPayloadPacket packet && packet.payload().equals(new Number(2)))) {
				failed.add("an allowed payload doesn't arrive: " + received);
			}
		} catch (RuntimeException e) {
			TestMod.LOGGER.error("FABRICATED-TEST payload decode predicate", e);
			failed.add(e.toString());
		} finally {
			channel.close();
		}
		return failed;
	}

	/** Has the channel receive a payload as a client sends it. */
	private static void receive(EmbeddedChannel channel, int value, boolean allow) {
		allowed = allow;
		ByteBuf bytes = Unpooled.buffer();
		ConfigurationProtocols.SERVERBOUND.codec().encode(bytes, new ServerboundCustomPayloadPacket(new Number(value)));
		channel.writeInbound(bytes);
	}
}
