package net.fabricmc.fabric.impl.networking.client;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientConfigurationPacketListenerImpl;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import net.fabricmc.fabric.api.client.networking.v1.C2SConfigurationChannelEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientConfigurationNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.fabricmc.fabric.impl.networking.ChanneledNetworkAddon;
import net.fabricmc.fabric.impl.networking.PayloadTypeRegistryImpl;

/** Client configuration-phase networking state. */
public final class ClientConfigurationNetworkAddon extends ChanneledNetworkAddon<ClientConfigurationNetworking.ConfigurationPayloadHandler<?>> {
	private final ClientConfigurationPacketListenerImpl listener;

	ClientConfigurationNetworkAddon(ClientConfigurationPacketListenerImpl listener) {
		super(ClientNetworkingImpl.CONFIGURATION, listener.getConnection());
		this.listener = listener;
	}

	@Override
	protected Set<Identifier> negotiatedChannels() {
		Set<Identifier> channels = new HashSet<>();
		for (Identifier id : PayloadTypeRegistryImpl.CONFIGURATION_C2S.ids()) {
			if (this.listener.hasChannel(id)) channels.add(id);
		}
		return channels;
	}

	/** A register or unregister packet of the server's, as upstream takes it: {@code canSend} changes at once, the event fires on the client's thread. */
	public void receiveRegistration(boolean register, List<Identifier> channels) {
		if (!changeChannels(register, channels)) return;
		Minecraft client = Minecraft.getInstance();
		client.execute(() -> {
			if (register) C2SConfigurationChannelEvents.REGISTER.invoker().onChannelRegister(this.listener, this, client, channels);
			else C2SConfigurationChannelEvents.UNREGISTER.invoker().onChannelUnregister(this.listener, this, client, channels);
		});
	}

	@Override
	public Packet<?> createPacket(CustomPacketPayload payload) {
		return ClientNetworkingImpl.createC2SPacket(payload);
	}

	/** Dispatches a payload NeoForge decoded on the network thread. */
	@SuppressWarnings({"unchecked", "rawtypes"})
	public void handle(CustomPacketPayload payload) {
		ClientConfigurationNetworking.ConfigurationPayloadHandler handler = getHandler(payload.type().id());
		if (handler == null) return;
		Context context = new Context(Minecraft.getInstance(), this.listener, this);
		handler.receive(payload, context);
	}

	private record Context(Minecraft client, ClientConfigurationPacketListenerImpl networkHandler, PacketSender responseSender)
			implements ClientConfigurationNetworking.Context {
	}
}
