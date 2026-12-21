package io.github.cmdralph.fabricated.testmod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import io.github.cmdralph.fabricated.api.FabricApiModule;
import io.github.cmdralph.fabricated.api.Fabricated;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.impl.networking.RegistrationPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/**
 * The client's half of {@link ChannelAnnouncementTest} (NET-19): in the world, the integrated server announces a channel
 * and withdraws it, with a packet made of Fabric API's {@code RegistrationPayload} (NET-20), which reaches the client
 * without being written. Fabric's {@code canSend} and channel events answer for each, on the client's thread.
 */
final class ClientChannelAnnouncementTest {
	private static final String MODULE = "fabric-networking-api-v1";
	private static final Identifier CHANNEL = TestMod.id("channel/announced");
	private static final int TIMEOUT_TICKS = 100;

	private static final List<String> EVENTS = new ArrayList<>();
	/** 0 before the announcement, 1 until it arrives, 2 until the withdrawal does, 3 once reported. */
	private static int step;
	private static int waited;

	private ClientChannelAnnouncementTest() {
	}

	static void register() {
		ClientChannelEvents.register((registered, channels) -> {
			if (channels.contains(CHANNEL)) EVENTS.add((registered ? "+" : "-") + (Minecraft.getInstance().isSameThread() ? "" : " off the client's thread"));
		});
		ClientTickEvents.END_CLIENT_TICK.register(ClientChannelAnnouncementTest::tick);
	}

	private static void tick(Minecraft client) {
		IntegratedServer server = client.getSingleplayerServer();
		if (step == 3 || server == null || client.player == null || client.player.tickCount <= 40) return;
		boolean own = Fabricated.get().flatMap(api -> api.fabricApiModule(MODULE)).map(module -> module.status() == FabricApiModule.Status.NATIVE).orElse(false);
		if (!own) {
			TestMod.LOGGER.info("FABRICATED-TEST client channel announcements SKIPPED: {} is another mod's, which announces channels its own way", MODULE);
			step = 3;
		} else if (step == 0) {
			announce(client, server, RegistrationPayload.REGISTER);
			step = 1;
		} else if (step == 1 && EVENTS.equals(List.of("+")) && ClientPlayNetworking.canSend(CHANNEL)) {
			announce(client, server, RegistrationPayload.UNREGISTER);
			step = 2;
			waited = 0;
		} else if (step == 2 && EVENTS.equals(List.of("+", "-")) && !ClientPlayNetworking.canSend(CHANNEL)) {
			report(List.of());
		} else if (++waited > TIMEOUT_TICKS) {
			report(List.of((step == 1 ? "after the announcement" : "after the withdrawal") + ": the events " + EVENTS + ", canSend "
					+ ClientPlayNetworking.canSend(CHANNEL)));
		}
	}

	private static void announce(Minecraft client, IntegratedServer server, CustomPacketPayload.Type<RegistrationPayload> type) {
		var id = client.player.getUUID();
		server.execute(() -> {
			ServerPlayer player = server.getPlayerList().getPlayer(id);
			if (player != null) player.connection.send(new ClientboundCustomPayloadPacket(new RegistrationPayload(type, List.of(CHANNEL))));
		});
	}

	private static void report(List<String> failed) {
		step = 3;
		TestMod.report("client channel announcements", failed, MODULE, Map.of());
	}
}
