package io.github.cmdralph.fabricated.testmod;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;

import io.github.cmdralph.fabricated.api.FabricApiModule;
import io.github.cmdralph.fabricated.api.Fabricated;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerConfigurationNetworking;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ServerCommonPacketListener;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.configuration.ConfigurationProtocols;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.neoforged.neoforge.network.payload.MinecraftRegisterPayload;
import net.neoforged.neoforge.network.payload.MinecraftUnregisterPayload;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/**
 * CI test mod part for {@code minecraft:register} and {@code unregister} packets that come after the join (NET-19), as a
 * server's plugin channels do on Paper and as a mod's receivers do on Fabric: a player made here joins the dedicated
 * server, and its client announces and withdraws channels from a thread of its own, as the network's does. Fabric's
 * {@code canSend}, {@code getSendable} and channel events answer for each packet, the events on the server's thread. The
 * same for a connection still configured. A client has the other half ({@link ClientChannelAnnouncementTest}).
 */
public final class ChannelAnnouncementTest implements ModInitializer {
	private static final String MODULE = "fabric-networking-api-v1";
	private static final UUID PROBE = UUID.fromString("0f6c2a1e-5d0b-4c7e-9a53-7b2f4e1d9c68");
	/** Ticks between two steps, over the three a task waits at most before the server runs it. */
	private static final int STEP_TICKS = 10;
	/** Channels no payload type is registered for, as a server's plugin has. */
	private static final Identifier EARLY = TestMod.id("channel/early");
	private static final Identifier LATE = TestMod.id("channel/late");
	private static final Identifier NEVER = TestMod.id("channel/never");
	private static final Identifier DECODED = TestMod.id("channel/decoded");
	/** Longer than the 128 characters Fabric API takes. */
	private static final Identifier TOO_LONG = TestMod.id("channel/" + "long".repeat(32));

	private final List<String> failed = new ArrayList<>();
	private final List<String> events = new ArrayList<>();
	private MinecraftServer server;
	private Connection connection;
	private ServerGamePacketListenerImpl play;
	private ServerConfigurationPacketListenerImpl configuration;
	/** A channel NeoForge negotiated for the player, which its client withdraws and announces again. */
	private Identifier negotiated;
	private int ticks;
	private int step;

	@Override
	public void onInitialize() {
		if (FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT) {
			ClientChannelAnnouncementTest.register();
			return;
		}
		ChannelEvents.register((listener, register, channels) -> {
			if (listener == this.configuration) record("configuration ", register, channels);
			else if (listener instanceof ServerGamePacketListenerImpl game && game.player.getUUID().equals(PROBE)) record("", register, channels);
		});
		// Before the join's announcement, as a packet that overtakes it: the announcement names it, and no other event fires.
		ServerPlayConnectionEvents.INIT.register((listener, s) -> {
			if (listener.player.getUUID().equals(PROBE)) deliver(listener, true, EARLY);
		});
		ServerTickEvents.END_SERVER_TICK.register(this::tick);
	}

	private void tick(MinecraftServer current) {
		if (!current.isDedicatedServer() || this.step < 0 || this.ticks++ % STEP_TICKS != 0) return;
		this.server = current;
		boolean own = Fabricated.get().flatMap(api -> api.fabricApiModule(MODULE)).map(module -> module.status() == FabricApiModule.Status.NATIVE).orElse(false);
		if (!own) {
			TestMod.LOGGER.info("FABRICATED-TEST channel announcements SKIPPED: {} is another mod's, which announces channels its own way", MODULE);
			this.step = -1;
			return;
		}
		try {
			step(this.step++);
		} catch (RuntimeException e) {
			TestMod.LOGGER.error("FABRICATED-TEST channel announcements", e);
			this.failed.add(e.toString());
			finish();
		}
	}

	private void step(int current) {
		switch (current) {
		case 0 -> join();
		case 1 -> {
			fromNetwork(() -> {
				deliver(this.play, true, LATE);
				deliver(this.play, false, this.negotiated, NEVER);
				deliver(this.configuration, true, LATE);
				deliver(this.configuration, false, LATE);
			});
			expectEvents("on the network's thread", List.of());
			expect("canSend of an announced channel, at once", ServerPlayNetworking.canSend(this.play.player, LATE), true);
			expect("canSend of a withdrawn negotiated channel, at once", ServerPlayNetworking.canSend(this.play.player, this.negotiated), false);
		}
		case 2 -> {
			expectEvents("after an announcement and a withdrawal", List.of("+" + names(LATE), "-" + names(this.negotiated, NEVER),
					"configuration +" + names(LATE), "configuration -" + names(LATE)));
			Set<Identifier> sendable = ServerPlayNetworking.getSendable(this.play.player);
			expect("getSendable has the announced channel", sendable.contains(LATE), true);
			expect("getSendable has the withdrawn one", sendable.contains(this.negotiated), false);
			expect("canSend of the configuration's withdrawn channel", ServerConfigurationNetworking.canSend(this.configuration, LATE), false);
			fromNetwork(() -> {
				deliver(this.play, true, this.negotiated);
				deliver(this.play, false, LATE);
				deliver(this.configuration, true, EARLY);
			});
		}
		case 3 -> {
			expectEvents("after the two were swapped", List.of("+" + names(this.negotiated), "-" + names(LATE), "configuration +" + names(EARLY)));
			expect("canSend of the channel announced again", ServerPlayNetworking.canSend(this.play.player, this.negotiated), true);
			expect("canSend of the channel withdrawn since", ServerPlayNetworking.canSend(this.play.player, LATE), false);
			expect("canSend of the configuration's announced channel", ServerConfigurationNetworking.canSend(this.configuration, EARLY), true);
			expect("getSendable of the configuration has it", ServerConfigurationNetworking.getSendable(this.configuration).contains(EARLY), true);
			fromNetwork(() -> deliverBytes(this.play, "Not An Id\0" + TOO_LONG + "\0" + DECODED + "\0"));
		}
		case 4 -> {
			expectEvents("after a packet with a name that is no id and one too long", List.of("+" + names(DECODED)));
			expect("canSend of the channel beside them", ServerPlayNetworking.canSend(this.play.player, DECODED), true);
			expect("canSend of the name too long", ServerPlayNetworking.canSend(this.play.player, TOO_LONG), false);
			// As NeoForge drops a phase's channels as the phase ends, which a client receives already in play.
			fromNetwork(() -> {
				deliver(this.play, false, MinecraftRegisterPayload.ID, this.negotiated);
				deliver(this.configuration, false, MinecraftRegisterPayload.ID, EARLY);
			});
		}
		case 5 -> {
			expectEvents("after NeoForge's change of phase", List.of());
			expect("canSend of a negotiated channel after it", ServerPlayNetworking.canSend(this.play.player, this.negotiated), true);
			expect("canSend of a configuration channel after it", ServerConfigurationNetworking.canSend(this.configuration, EARLY), true);
			finish();
		}
		default -> throw new IllegalStateException("No step " + current);
		}
	}

	private void join() {
		CommonListenerCookie cookie = CommonListenerCookie.createInitial(new GameProfile(PROBE, "fabricated_probe"), false);
		Connection configuring = connect();
		this.configuration = new ServerConfigurationPacketListenerImpl(this.server, configuring,
				CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), "[Fabricated probe]"), false));
		configuring.setupInboundProtocol(ConfigurationProtocols.SERVERBOUND, this.configuration);
		this.connection = connect();
		// A subclass, as NeoForge's game test players are: it sends no configs to a player that skipped configuration.
		ServerPlayer player = new ServerPlayer(this.server, this.server.overworld(), cookie.gameProfile(), cookie.clientInformation()) {
		};
		this.server.getPlayerList().placeNewPlayer(this.connection, player, cookie);
		this.play = player.connection;

		Set<Identifier> sendable = ServerPlayNetworking.getSendable(player);
		this.negotiated = sendable.stream().filter(id -> id.getNamespace().equals(EARLY.getNamespace()) && !id.equals(EARLY))
				.sorted((a, b) -> a.toString().compareTo(b.toString())).findFirst()
				.orElseThrow(() -> new IllegalStateException("No channel of the test mod's is negotiated: " + sendable));
		expect("getSendable has the channel announced before the join's announcement", sendable.contains(EARLY), true);
		expectEvents("at the join", List.of("+" + names(sendable.toArray(Identifier[]::new))));
	}

	/** A connection of a client that has NeoForge and every channel, as NeoForge's own tests make one. */
	private static Connection connect() {
		Connection connection = new Connection(PacketFlow.SERVERBOUND);
		new EmbeddedChannel(connection);
		NetworkRegistry.configureMockConnection(connection);
		return connection;
	}

	private void finish() {
		this.step = -1;
		if (this.play != null) this.play.onDisconnect(new DisconnectionDetails(Component.literal("Fabricated test")));
		if (this.configuration != null) this.configuration.onDisconnect(new DisconnectionDetails(Component.literal("Fabricated test")));
		TestMod.report("channel announcements", this.failed, MODULE, Map.of());
	}

	private static void deliver(ServerCommonPacketListener listener, boolean register, Identifier... channels) {
		listener.handleCustomPayload(new ServerboundCustomPayloadPacket(register ? new MinecraftRegisterPayload(Set.of(channels))
				: new MinecraftUnregisterPayload(Set.of(channels))));
	}

	/** A register packet as it comes over the network, NeoForge's codec reading the names. */
	private static void deliverBytes(ServerCommonPacketListener listener, String channels) {
		FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
		try {
			buf.writeUtf("minecraft:register");
			buf.writeBytes(channels.getBytes(StandardCharsets.US_ASCII));
			listener.handleCustomPayload(ServerboundCustomPayloadPacket.STREAM_CODEC.decode(buf));
		} finally {
			buf.release();
		}
	}

	/** Runs what the network's thread would, and waits for it. */
	private void fromNetwork(Runnable task) {
		List<Throwable> thrown = new ArrayList<>();
		Thread thread = new Thread(task, "Fabricated test client");
		thread.setUncaughtExceptionHandler((t, e) -> thrown.add(e));
		thread.start();
		try {
			thread.join();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(e);
		}
		if (!thrown.isEmpty()) throw new IllegalStateException("The client's packets failed", thrown.get(0));
	}

	private void record(String phase, boolean register, List<Identifier> channels) {
		String event = phase + (register ? "+" : "-") + names(channels.toArray(Identifier[]::new));
		this.events.add(this.server.isSameThread() ? event : event + " on " + Thread.currentThread().getName());
	}

	/** Channels as an event names them, in any order: NeoForge's payload keeps them in a set. */
	private static String names(Identifier... channels) {
		return java.util.Arrays.stream(channels).map(Identifier::toString).sorted().toList().toString();
	}

	/** The events since the last call: the play ones in their order, then the configuration's in theirs. */
	private void expectEvents(String when, List<String> expected) {
		List<String> seen = new ArrayList<>(this.events);
		this.events.clear();
		if (!seen.equals(expected)) this.failed.add(when + ": the events " + seen + ", not " + expected);
	}

	private void expect(String what, boolean actual, boolean expected) {
		if (actual != expected) this.failed.add(what + ": " + actual);
	}
}
