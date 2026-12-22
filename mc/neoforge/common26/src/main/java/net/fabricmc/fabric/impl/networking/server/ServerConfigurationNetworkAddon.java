package net.fabricmc.fabric.impl.networking.server;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;

import net.fabricmc.fabric.api.networking.v1.ClientboundConfigurationChannelEvents;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.fabricmc.fabric.api.networking.v1.ServerConfigurationNetworking;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.fabricmc.fabric.api.networking.v1.context.PacketContextProvider;
import net.fabricmc.fabric.impl.networking.ChanneledNetworkAddon;
import net.fabricmc.fabric.impl.networking.PayloadTypeRegistryImpl;
import net.fabricmc.fabric.mixin.networking.accessor.ServerCommonPacketListenerImplAccessor;

/** Configuration-phase networking state of one connection. */
public final class ServerConfigurationNetworkAddon extends ChanneledNetworkAddon<ServerConfigurationNetworking.ConfigurationPacketHandler<?>> {
	private final ServerConfigurationPacketListenerImpl listener;
	private volatile @Nullable String clientBrand;

	ServerConfigurationNetworkAddon(ServerConfigurationPacketListenerImpl listener) {
		super(ServerNetworkingImpl.CONFIGURATION, listener.getConnection());
		this.listener = listener;
	}

	@Override
	protected Set<Identifier> negotiatedChannels() {
		Set<Identifier> channels = new HashSet<>();
		for (Identifier id : PayloadTypeRegistryImpl.CLIENTBOUND_CONFIGURATION.ids()) {
			if (this.listener.hasChannel(id)) channels.add(id);
		}
		return channels;
	}

	/** A register or unregister packet of the client's, as upstream takes it: {@code canSend} changes at once, the event fires on the server's thread. */
	public void receiveRegistration(boolean register, List<Identifier> channels) {
		if (!changeChannels(register, channels)) return;
		MinecraftServer server = server();
		server.execute(() -> {
			if (register) ClientboundConfigurationChannelEvents.REGISTER.invoker().onChannelRegister(this.listener, this, server, channels);
			else ClientboundConfigurationChannelEvents.UNREGISTER.invoker().onChannelUnregister(this.listener, this, server, channels);
		});
	}

	@Override
	public Packet<?> createPacket(CustomPacketPayload payload) {
		return ServerNetworkingImpl.createClientboundPacket(payload);
	}

	/** Whether this configuration phase was entered from play through {@code ServerPlayNetworking.reconfigure}. */
	public boolean isReconfiguring() {
		return ServerNetworkingImpl.RECONFIGURING.contains(this.connection);
	}

	/** The brand the client sent, as upstream's internals give it (fabric-mod-protocol-api-v1 names it to a client it refuses), or null before. */
	public @Nullable String getClientBrand() {
		return this.clientBrand;
	}

	public void setClientBrand(String brand) {
		this.clientBrand = brand;
	}

	public MinecraftServer server() {
		return ((ServerCommonPacketListenerImplAccessor) this.listener).getServer();
	}

	/** Dispatches a payload NeoForge decoded on the network thread (as Fabric documents for this phase). */
	@SuppressWarnings({"unchecked", "rawtypes"})
	public void handle(CustomPacketPayload payload) {
		ServerConfigurationNetworking.ConfigurationPacketHandler handler = getHandler(payload.type().id());
		if (handler == null) return;
		Context context = new Context(server(), this.listener, this);
		PacketContext.runWithContext((PacketContextProvider) this.connection, () -> handler.receive(payload, context));
	}

	private record Context(MinecraftServer server, ServerConfigurationPacketListenerImpl packetListener, PacketSender responseSender)
			implements ServerConfigurationNetworking.Context {
	}
}
