package io.github.cmdralph.fabricated.testmod;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.embedded.EmbeddedChannel;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.Connection;
import net.minecraft.network.UnconfiguredPipelineHandler;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.configuration.ConfigurationProtocols;
import net.minecraft.network.protocol.configuration.ServerConfigurationPacketListener;
import net.neoforged.neoforge.network.filters.GenericPacketSplitter;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.payload.SplitPacketPayload;

/**
 * CI test mod part for the largest size of a payload that comes in NeoForge's parts (NET-17). NeoForge joins and decodes
 * those in a payload handler of its own, on the server's thread, where a failure is logged and the connection stays open:
 * a payload over its type's size must disconnect the sender there too. {@link LargePayloadTest} has the types, and the
 * sizes a whole packet may have. The parts are handed to NeoForge's handler as its registry hands them over.
 */
public final class SplitPayloadLimitTest implements ModInitializer {
	private static final String MODULE = "fabric-networking-api-v1";
	/** NeoForge's marks of a first part and a last one. */
	private static final byte FIRST = 1;
	private static final byte LAST = 2;
	/** What Forgified Fabric API answers for each payload that is to be refused, as in {@link LargePayloadTest} (PROVIDER-24). */
	private static final Map<String, String> PROVIDERS_ANSWERS = new HashMap<>();

	@Override
	public void onInitialize() {
		if (!FabricLoader.getInstance().isModLoaded(MODULE)) return;
		ServerLifecycleEvents.SERVER_STARTED.register(server -> TestMod.report("split payload limit", check(), MODULE, PROVIDERS_ANSWERS));
	}

	private static List<String> check() {
		List<String> failed = new ArrayList<>();
		try {
			expect(failed, "a payload of the size", LargePayloadTest.LIMITED, LargePayloadTest.LIMIT, true);
			expect(failed, "a payload over the size", LargePayloadTest.LIMITED, 2 * LargePayloadTest.LIMIT, false);
			expect(failed, "a payload of a size too small to be kept, over what one packet may be", LargePayloadTest.SMALL, 9_000_000, false);
			expect(failed, "a payload of a type registered without a size", LargePayloadTest.PLAIN, 9_000_000, true);
			checkOtherFailure(failed);
		} catch (ReflectiveOperationException | RuntimeException e) {
			TestMod.LOGGER.error("FABRICATED-TEST split payload limit", e);
			failed.add(e.toString());
		}
		return failed;
	}

	private static void expect(List<String> failed, String what, CustomPacketPayload.Type<LargePayloadTest.Blob> type, int size, boolean arrives) throws ReflectiveOperationException {
		int before = LargePayloadTest.DECODED.get(type.id()).get();
		Result result = receive(encode(new LargePayloadTest.Blob(type, new byte[size])));
		int decoded = LargePayloadTest.DECODED.get(type.id()).get() - before;
		if (!arrives) {
			for (String answer : List.of("is decoded 1 time(s)", "is handled 1 time(s)", "disconnects the sender 0 time(s)")) {
				PROVIDERS_ANSWERS.put(what + " " + answer, LargePayloadTest.SIZE_UNREAD);
			}
		}
		if (result.thrown() != null) failed.add(what + " is refused where NeoForge only logs it: " + result.thrown());
		if (decoded != (arrives ? 1 : 0)) failed.add(what + " is decoded " + decoded + " time(s)");
		if (result.handled() != (arrives ? 1 : 0)) failed.add(what + " is handled " + result.handled() + " time(s)");
		if (result.disconnected() != (arrives ? 0 : 1)) failed.add(what + " disconnects the sender " + result.disconnected() + " time(s)");
	}

	/** Any other packet that can't be decoded is NeoForge's to handle, as before: a packet of a type there is none of. */
	private static void checkOtherFailure(List<String> failed) throws ReflectiveOperationException {
		Result result = receive(new byte[] {127, 0, 0, 0});
		if (result.thrown() == null) failed.add("a packet of an unknown type no longer fails in NeoForge's handler");
		if (result.disconnected() != 0) failed.add("a packet of an unknown type disconnects the sender");
	}

	private record Result(Throwable thrown, int handled, int disconnected) {
	}

	private static byte[] encode(CustomPacketPayload payload) {
		ByteBuf bytes = Unpooled.buffer();
		try {
			ConfigurationProtocols.SERVERBOUND.codec().encode(bytes, new ServerboundCustomPayloadPacket(payload));
			return ByteBufUtil.getBytes(bytes);
		} finally {
			bytes.release();
		}
	}

	/** Hands NeoForge's splitter a packet in two parts, and tells what came of it. */
	private static Result receive(byte[] packet) throws ReflectiveOperationException {
		Connection connection = new Connection(PacketFlow.SERVERBOUND);
		EmbeddedChannel channel = new EmbeddedChannel(new ChannelInitializer<>() {
			@Override
			protected void initChannel(Channel ch) {
				ch.pipeline().addLast("decoder", new UnconfiguredPipelineHandler.Inbound())
						.addLast(GenericPacketSplitter.CHANNEL_HANDLER_NAME, new GenericPacketSplitter()).addLast("packet_handler", connection);
			}
		});
		try {
			connection.setupInboundProtocol(ConfigurationProtocols.SERVERBOUND, LargePayloadTest.listener(ServerConfigurationPacketListener.class, new ArrayList<>()));
			int[] handled = new int[1];
			int[] disconnected = new int[1];
			IPayloadContext context = (IPayloadContext) Proxy.newProxyInstance(SplitPayloadLimitTest.class.getClassLoader(), new Class<?>[] {IPayloadContext.class}, (proxy, method, args) -> {
				switch (method.getName()) {
				case "connection" -> {
					return connection;
				}
				case "enqueueWork" -> {
					((Runnable) args[0]).run();
					return CompletableFuture.completedFuture(null);
				}
				case "handle" -> handled[0]++;
				case "disconnect" -> disconnected[0]++;
				default -> {
					if (method.isDefault()) return InvocationHandler.invokeDefault(proxy, method, args);
					throw new UnsupportedOperationException(method.toString());
				}
				}
				return null;
			});
			Method handle = GenericPacketSplitter.class.getDeclaredMethod("handle", SplitPacketPayload.class, IPayloadContext.class);
			handle.setAccessible(true);
			Throwable thrown = null;
			try {
				int half = packet.length / 2;
				handle.invoke(null, part(FIRST, packet, 0, half), context);
				handle.invoke(null, part(LAST, packet, half, packet.length), context);
			} catch (InvocationTargetException e) {
				thrown = e.getCause();
			}
			return new Result(thrown, handled[0], disconnected[0]);
		} finally {
			channel.close();
		}
	}

	private static SplitPacketPayload part(byte mark, byte[] packet, int from, int to) {
		byte[] part = new byte[to - from + 1];
		part[0] = mark;
		System.arraycopy(packet, from, part, 1, to - from);
		return new SplitPacketPayload(part);
	}
}
