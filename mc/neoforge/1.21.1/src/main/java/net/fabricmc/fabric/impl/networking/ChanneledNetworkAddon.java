package net.fabricmc.fabric.impl.networking;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.jspecify.annotations.Nullable;

import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.resources.ResourceLocation;

import io.github.cmdralph.fabricated.core.runtime.AnnouncedChannels;
import net.fabricmc.fabric.api.networking.v1.PacketSender;

/**
 * Per-connection state of one networking phase: the receivers registered for this connection only, and the
 * {@link PacketSender} used to reply. Which channels the other side can receive is answered by NeoForge's channel
 * negotiation (see subclasses) and then by the other side's {@code minecraft:register} and {@code unregister}
 * packets (NET-19).
 *
 * @param <H> handler type of the phase
 */
public abstract class ChanneledNetworkAddon<H> implements PacketSender {
	protected final GlobalReceiverRegistry<H> globalReceivers;
	protected final Connection connection;
	private final Map<ResourceLocation, H> receivers = new ConcurrentHashMap<>();
	private final AnnouncedChannels<ResourceLocation> announced;

	protected ChanneledNetworkAddon(GlobalReceiverRegistry<H> globalReceivers, Connection connection) {
		this(globalReceivers, connection, true);
	}

	/** @param events whether register packets fire channel events from the start; false in play, where the join's announcement ({@link #announceSendable}) starts them */
	protected ChanneledNetworkAddon(GlobalReceiverRegistry<H> globalReceivers, Connection connection, boolean events) {
		this.globalReceivers = globalReceivers;
		this.connection = connection;
		this.announced = new AnnouncedChannels<>(events);
	}

	public boolean registerChannel(ResourceLocation channelName, H handler) {
		Objects.requireNonNull(channelName, "Channel name cannot be null");
		Objects.requireNonNull(handler, "Packet handler cannot be null");
		return this.receivers.putIfAbsent(channelName, handler) == null;
	}

	public @Nullable H unregisterChannel(ResourceLocation channelName) {
		Objects.requireNonNull(channelName, "Channel name cannot be null");
		return this.receivers.remove(channelName);
	}

	/** Handler for an incoming payload: this connection's own receiver first, then the global one. */
	public @Nullable H getHandler(ResourceLocation channelName) {
		H handler = this.receivers.get(channelName);
		return handler != null ? handler : this.globalReceivers.getHandler(channelName);
	}

	public Set<ResourceLocation> getReceivableChannels() {
		Set<ResourceLocation> channels = new HashSet<>(this.globalReceivers.getChannels());
		channels.addAll(this.receivers.keySet());
		return channels;
	}

	public Set<ResourceLocation> getSendableChannels() {
		return this.announced.over(negotiatedChannels());
	}

	/** The channels NeoForge negotiated for this phase, among those of the payload types Fabric mods registered. */
	protected Set<ResourceLocation> negotiatedChannels() {
		return Set.of();
	}

	/** Takes a register or unregister packet of the other side's; returns whether its channel event is to fire. */
	protected boolean changeChannels(boolean register, List<ResourceLocation> channels) {
		return this.announced.change(register, channels, register ? Set.of() : negotiatedChannels());
	}

	/** The sendable channels, for the join's announcement: each register packet after it fires an event of its own. */
	public List<ResourceLocation> announceSendable() {
		return List.copyOf(this.announced.announce(negotiatedChannels()));
	}

	@Override
	public void sendPacket(Packet<?> packet, @Nullable PacketSendListener callback) {
		Objects.requireNonNull(packet, "Packet cannot be null");
		this.connection.send(packet, callback);
	}

	@Override
	public void disconnect(Component disconnectReason) {
		Objects.requireNonNull(disconnectReason, "Disconnect reason cannot be null");
		this.connection.disconnect(disconnectReason);
	}
}
