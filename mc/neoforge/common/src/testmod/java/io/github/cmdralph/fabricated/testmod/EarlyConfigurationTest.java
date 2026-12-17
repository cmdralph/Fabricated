package io.github.cmdralph.fabricated.testmod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import com.mojang.authlib.GameProfile;
import io.netty.channel.Channel;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.embedded.EmbeddedChannel;

import io.github.cmdralph.fabricated.api.FabricApiModule;
import io.github.cmdralph.fabricated.api.Fabricated;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerConfigurationConnectionEvents;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.network.protocol.configuration.ClientboundSelectKnownPacks;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;

/**
 * CI test mod part for {@code ServerConfigurationConnectionEvents.BEFORE_CONFIGURE} (NET-15): the dedicated server
 * configures a connection made here, a client without NeoForge. The two tasks the event's listener adds run one after the
 * other, each once the one before it is complete, before the game's configuration starts and {@code CONFIGURE} fires.
 * Another mod may refuse such a client in either event, as Tech Reborn does (CI-18): the connection stays open here, and
 * CI fails on the line logged for it where no such mod is installed ({@code early-configuration-refused}). Where another
 * mod's early task runs first, as Fabric API's mod protocol sync does with a mod declaring a protocol the client must
 * have, this client can't answer it, and the check is skipped, naming that task (CI-18).
 */
public final class EarlyConfigurationTest implements ModInitializer {
	private static final String MODULE = "fabric-networking-api-v1";
	private static final String SKIPPED = "skipped: ";
	/** How the game names the task in progress when another is reported complete (ServerConfigurationPacketListenerImpl). */
	private static final String CURRENT_TASK = "current task: ";

	/** A task sending a ping of its number, which the test finds among what the server sent. */
	private record Ping(int id) implements ConfigurationTask {
		@Override
		public void start(Consumer<Packet<?>> sender) {
			sender.accept(new ClientboundPingPacket(id));
		}

		@Override
		public Type type() {
			return new Type("fabricated_testmod:early_" + id);
		}
	}

	@Override
	public void onInitialize() {
		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			if (!server.isDedicatedServer()) return;
			boolean own = Fabricated.get().flatMap(api -> api.fabricApiModule(MODULE)).map(module -> module.status() == FabricApiModule.Status.NATIVE).orElse(false);
			if (!own) {
				TestMod.LOGGER.info("FABRICATED-TEST early configuration tasks SKIPPED: {} is another mod's, which configures connections its own way", MODULE);
				return;
			}
			List<String> failed = check(server);
			if (failed.size() == 1 && failed.getFirst().startsWith(SKIPPED)) {
				TestMod.LOGGER.info("FABRICATED-TEST early configuration tasks SKIPPED: {}", failed.getFirst().substring(SKIPPED.length()));
				return;
			}
			TestMod.report("early configuration tasks", failed, MODULE, Map.of());
		});
	}

	private static List<String> check(MinecraftServer server) {
		List<String> failed = new ArrayList<>();
		Connection connection = new Connection(PacketFlow.SERVERBOUND);
		EmbeddedChannel channel = new EmbeddedChannel(new ChannelInitializer<>() {
			@Override
			protected void initChannel(Channel ch) {
				connection.configurePacketHandler(ch.pipeline());
			}
		});
		// Not a valid player name, so it can't be taken for a player of this server.
		List<String> refusals = new ArrayList<>();
		ServerConfigurationPacketListenerImpl probe = new ServerConfigurationPacketListenerImpl(server, connection,
				CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), "[Fabricated probe]"), false)) {
			@Override
			public void disconnect(DisconnectionDetails details) {
				refusals.add(details.reason().getString());
				TestMod.LOGGER.info("FABRICATED-TEST early configuration client refused: {}", details.reason().getString());
			}
		};
		List<String> events = new ArrayList<>();
		ServerConfigurationConnectionEvents.BEFORE_CONFIGURE.register((listener, s) -> {
			if (listener != probe) return;
			events.add("before");
			ConfigurationTest.addTask(listener, new Ping(1));
			ConfigurationTest.addTask(listener, new Ping(2));
		});
		ServerConfigurationConnectionEvents.CONFIGURE.register((listener, s) -> {
			if (listener == probe) events.add("configure");
		});
		try {
			// NeoForge's negotiation ends with the client's answer to its ping.
			probe.handlePong(new ServerboundPongPacket(0));
			List<String> started = sent(channel);
			if (started.isEmpty() && events.equals(List.of("before"))) {
				// Such a task may refuse this client too, as Fabric API's mod protocol sync does a client without Fabric API.
				String other = otherTask(probe);
				if (other != null) return List.of(SKIPPED + "another mod's early configuration task, " + other
						+ ", runs before the check's, and this client without mods can't answer it"
						+ (refusals.isEmpty() ? "" : " (it refused the client: " + refusals + ")"));
			}
			expect(failed, "as it starts", events, "[before]", started, "[1]");
			ConfigurationTest.completeTask(probe, new Ping(1).type());
			expect(failed, "once the first task is complete", events, "[before]", sent(channel), "[2]");
			ConfigurationTest.completeTask(probe, new Ping(2).type());
			expect(failed, "once both are", events, "[before, configure]", sent(channel), "[game]");
		} catch (RuntimeException e) {
			TestMod.LOGGER.error("FABRICATED-TEST early configuration tasks", e);
			failed.add(e.toString());
		} finally {
			probe.onDisconnect(new DisconnectionDetails(Component.literal("Fabricated test")));
			channel.close();
		}
		if (!failed.isEmpty() && !refusals.isEmpty()) failed.add("the server refused the client: " + refusals);
		return failed;
	}

	/**
	 * The task of another mod in progress where the check's first task should be, or null: the game names the task in
	 * progress when another is reported complete.
	 */
	private static String otherTask(ServerConfigurationPacketListenerImpl probe) {
		try {
			ConfigurationTest.completeTask(probe, new Ping(1).type());
			return null;
		} catch (IllegalStateException e) {
			String message = String.valueOf(e.getMessage());
			int at = message.indexOf(CURRENT_TASK);
			if (at < 0) return null;
			String task = message.substring(at + CURRENT_TASK.length()).split(",", 2)[0].trim();
			return task.equals("null") || task.startsWith("fabricated_testmod:") ? null : task;
		}
	}

	private static void expect(List<String> failed, String when, List<String> events, String expectedEvents, List<String> sent, String expectedSent) {
		if (!events.toString().equals(expectedEvents)) failed.add(when + ": the events " + events + ", not " + expectedEvents);
		if (!sent.toString().equals(expectedSent)) failed.add(when + ": the tasks started " + sent + ", not " + expectedSent);
	}

	/** The tasks that started since the last call, by what they send: the test's pings, and the game's first request. */
	private static List<String> sent(EmbeddedChannel channel) {
		List<String> sent = new ArrayList<>();
		for (Object message = channel.readOutbound(); message != null; message = channel.readOutbound()) {
			if (message instanceof ClientboundPingPacket ping && ping.getId() != 0) sent.add(String.valueOf(ping.getId()));
			if (message instanceof ClientboundSelectKnownPacks) sent.add("game");
		}
		return sent;
	}
}
