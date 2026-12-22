package net.fabricmc.fabric.impl.networking.server;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

import net.fabricmc.fabric.api.networking.v1.ClientboundPlayChannelEvents;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.fabricmc.fabric.api.networking.v1.context.PacketContextProvider;
import net.fabricmc.fabric.impl.networking.ChanneledNetworkAddon;
import net.fabricmc.fabric.impl.networking.PayloadTypeRegistryImpl;

/** Play-phase networking state of one player connection. */
public final class ServerPlayNetworkAddon extends ChanneledNetworkAddon<ServerPlayNetworking.PlayPayloadHandler<?>> {
	private volatile @Nullable Set<Identifier> sendable;
	private final ServerGamePacketListenerImpl listener;
	private boolean requestedReconfigure;

	ServerPlayNetworkAddon(ServerGamePacketListenerImpl listener) {
		super(ServerNetworkingImpl.PLAY, listener.getConnection(), false);
		this.listener = listener;
	}

	/** Channels the client accepts, as negotiated by NeoForge, among the payloads Fabric mods registered. */
	@Override
	protected Set<Identifier> negotiatedChannels() {
		// Channels are negotiated before the play phase, so this is worked out once.
		Set<Identifier> channels = this.sendable;
		if (channels == null) {
			Set<Identifier> found = new HashSet<>();
			for (Identifier id : PayloadTypeRegistryImpl.CLIENTBOUND_PLAY.ids()) {
				if (this.listener.hasChannel(id)) found.add(id);
			}
			this.sendable = channels = Set.copyOf(found);
		}
		return channels;
	}

	/** A register or unregister packet of the client's, as upstream takes it: {@code canSend} changes at once, the event fires on the server's thread. */
	public void receiveRegistration(boolean register, List<Identifier> channels) {
		if (!changeChannels(register, channels)) return;
		MinecraftServer server = this.listener.player.level().getServer();
		server.execute(() -> {
			if (register) ClientboundPlayChannelEvents.REGISTER.invoker().onChannelRegister(this.listener, this, server, channels);
			else ClientboundPlayChannelEvents.UNREGISTER.invoker().onChannelUnregister(this.listener, this, server, channels);
		});
	}

	@Override
	public Packet<?> createPacket(CustomPacketPayload payload) {
		return ServerNetworkingImpl.createClientboundPacket(payload);
	}

	public void reconfigure() {
		if (this.requestedReconfigure) throw new IllegalStateException("Already requested reconfigure");
		this.requestedReconfigure = true;
		ServerNetworkingImpl.RECONFIGURING.add(this.connection);
		this.listener.switchToConfig();
	}

	/** Dispatches a payload NeoForge decoded on the server thread. */
	@SuppressWarnings({"unchecked", "rawtypes"})
	public void handle(CustomPacketPayload payload) {
		ServerPlayNetworking.PlayPayloadHandler handler = getHandler(payload.type().id());
		if (handler == null) return;
		ServerPlayer player = this.listener.player;
		Context context = new Context(player.level().getServer(), player, this);
		PacketContext.runWithContext((PacketContextProvider) this.connection, () -> handler.receive(payload, context));
	}

	private record Context(MinecraftServer server, ServerPlayer player, PacketSender responseSender) implements ServerPlayNetworking.Context {
	}
}
