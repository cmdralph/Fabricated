package net.fabricmc.fabric.impl.networking.client;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ServerboundPlayChannelEvents;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.fabricmc.fabric.api.networking.v1.context.PacketContextProvider;
import net.fabricmc.fabric.impl.networking.ChanneledNetworkAddon;
import net.fabricmc.fabric.impl.networking.PayloadTypeRegistryImpl;

/** Client play-phase networking state. */
public final class ClientPlayNetworkAddon extends ChanneledNetworkAddon<ClientPlayNetworking.PlayPayloadHandler<?>> {
	private volatile @Nullable Set<Identifier> sendable;
	private final ClientPacketListener listener;

	ClientPlayNetworkAddon(ClientPacketListener listener) {
		super(ClientNetworkingImpl.PLAY, listener.getConnection(), false);
		this.listener = listener;
	}

	@Override
	protected Set<Identifier> negotiatedChannels() {
		// Channels are negotiated before the play phase, so this is worked out once.
		Set<Identifier> channels = this.sendable;
		if (channels == null) {
			Set<Identifier> found = new HashSet<>();
			for (Identifier id : PayloadTypeRegistryImpl.SERVERBOUND_PLAY.ids()) {
				if (this.listener.hasChannel(id)) found.add(id);
			}
			this.sendable = channels = Set.copyOf(found);
		}
		return channels;
	}

	/** A register or unregister packet of the server's, as upstream takes it: {@code canSend} changes at once, the event fires on the client's thread. */
	public void receiveRegistration(boolean register, List<Identifier> channels) {
		if (!changeChannels(register, channels)) return;
		Minecraft client = Minecraft.getInstance();
		client.execute(() -> {
			if (register) ServerboundPlayChannelEvents.REGISTER.invoker().onChannelRegister(this.listener, this, client, channels);
			else ServerboundPlayChannelEvents.UNREGISTER.invoker().onChannelUnregister(this.listener, this, client, channels);
		});
	}

	@Override
	public Packet<?> createPacket(CustomPacketPayload payload) {
		return ClientNetworkingImpl.createServerboundPacket(payload);
	}

	/** Dispatches a payload NeoForge decoded on the render thread. */
	@SuppressWarnings({"unchecked", "rawtypes"})
	public void handle(CustomPacketPayload payload) {
		ClientPlayNetworking.PlayPayloadHandler handler = getHandler(payload.type().id());
		if (handler == null) return;
		Minecraft client = Minecraft.getInstance();
		Context context = new Context(client, client.player, this);
		PacketContext.runWithContext((PacketContextProvider) this.connection, () -> handler.receive(payload, context));
	}

	private record Context(Minecraft client, LocalPlayer player, PacketSender responseSender) implements ClientPlayNetworking.Context {
	}
}
