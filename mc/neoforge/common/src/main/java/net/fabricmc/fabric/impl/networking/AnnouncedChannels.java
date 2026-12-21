package net.fabricmc.fabric.impl.networking;

import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import net.minecraft.resources.Identifier;

/**
 * What the other side of a connection said in one phase with {@code minecraft:register} and {@code unregister}
 * packets: the channels it receives beyond NeoForge's negotiated ones, and those of them it withdrew (NET-19). The
 * packets come on the network thread, the questions from any.
 */
final class AnnouncedChannels {
	/** Fabric API's default limit of the channels one side may announce ({@code fabric.networking.maxChannels}). */
	private static final int MAX_CHANNELS = 8192;

	private final Set<Identifier> registered = new HashSet<>();
	private final Set<Identifier> unregistered = new HashSet<>();
	private boolean events;
	/** The last answer and the negotiated channels it was worked out from, until a packet changes it. */
	private Set<Identifier> negotiated;
	private Set<Identifier> sendable;

	/** @param events whether a packet's channel event fires from the start, rather than from the join's announcement on */
	AnnouncedChannels(boolean events) {
		this.events = events;
	}

	/** Takes a packet's channels; returns whether its channel event is to fire. */
	synchronized boolean change(boolean register, Collection<Identifier> channels) {
		Set<Identifier> to = register ? this.registered : this.unregistered;
		Set<Identifier> from = register ? this.unregistered : this.registered;
		for (Identifier channel : channels) {
			from.remove(channel);
			if (to.size() < MAX_CHANNELS) to.add(channel);
		}
		this.sendable = null;
		return this.events;
	}

	/** The channels the other side receives now: {@code negotiated}, with what it announced and withdrew since. */
	synchronized Set<Identifier> over(Set<Identifier> negotiated) {
		if (this.registered.isEmpty() && this.unregistered.isEmpty()) return negotiated;
		if (this.sendable == null || this.negotiated != negotiated) {
			Set<Identifier> channels = new HashSet<>(negotiated);
			channels.addAll(this.registered);
			channels.removeAll(this.unregistered);
			this.negotiated = negotiated;
			this.sendable = Collections.unmodifiableSet(channels);
		}
		return this.sendable;
	}

	/** {@link #over} for the join's announcement, which names these: each packet after it fires an event of its own. */
	synchronized Set<Identifier> announce(Set<Identifier> negotiated) {
		this.events = true;
		return over(negotiated);
	}
}
