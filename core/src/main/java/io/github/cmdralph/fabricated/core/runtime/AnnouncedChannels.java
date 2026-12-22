package io.github.cmdralph.fabricated.core.runtime;

import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * What the other side of a connection said in one phase with {@code minecraft:register} and {@code unregister}
 * packets: the channels it receives beyond the negotiated ones, and the negotiated ones it withdrew (NET-19). The
 * names are the other side's to choose, so what is kept is bounded: announced ones to 8192 names of 128 characters,
 * withdrawn ones to negotiated channels, the only ones a withdrawal has to be remembered for. The packets come on the
 * network thread, the questions from any.
 *
 * @param <C> a channel's name, whose {@code toString} is the name as it is sent
 */
public final class AnnouncedChannels<C> {
	/** Fabric API's default limit of the channels one side may announce ({@code fabric.networking.maxChannels}). */
	private static final int MAX_CHANNELS = 8192;
	/** Fabric API's default limit of a channel name's length ({@code fabric.networking.maxChannelNameLength}). */
	private static final int MAX_NAME_LENGTH = 128;

	private final Set<C> registered = new HashSet<>();
	private final Set<C> withdrawn = new HashSet<>();
	private boolean events;
	/** The last answer and the negotiated channels it was worked out from, until a packet changes it. */
	private Set<C> negotiated;
	private Set<C> sendable;

	/** @param events whether a packet's channel event fires from the start, rather than from the join's announcement on */
	public AnnouncedChannels(boolean events) {
		this.events = events;
	}

	/** Whether a channel's name is short enough to be taken: Fabric API refuses a longer one. */
	public static boolean fits(Object channel) {
		return channel.toString().length() <= MAX_NAME_LENGTH;
	}

	/**
	 * Takes a packet's channels, those that {@linkplain #fits fit}.
	 *
	 * @param negotiated the negotiated channels as they are after the packet, read for a withdrawal only
	 * @return whether the packet's channel event is to fire
	 */
	public synchronized boolean change(boolean register, Collection<C> channels, Set<C> negotiated) {
		for (C channel : channels) {
			if (!fits(channel)) continue;
			if (register) {
				this.withdrawn.remove(channel);
				if (this.registered.size() < MAX_CHANNELS) this.registered.add(channel);
			} else {
				this.registered.remove(channel);
				if (negotiated.contains(channel)) this.withdrawn.add(channel);
			}
		}
		this.sendable = null;
		return this.events;
	}

	/** The channels the other side receives now: {@code negotiated}, with what it announced and withdrew since. */
	public synchronized Set<C> over(Set<C> negotiated) {
		if (this.registered.isEmpty() && this.withdrawn.isEmpty()) return negotiated;
		if (this.sendable == null || this.negotiated != negotiated) {
			Set<C> channels = new HashSet<>(negotiated);
			channels.addAll(this.registered);
			channels.removeAll(this.withdrawn);
			this.negotiated = negotiated;
			this.sendable = Collections.unmodifiableSet(channels);
		}
		return this.sendable;
	}

	/** {@link #over} for the join's announcement, which names these: each packet after it fires an event of its own. */
	public synchronized Set<C> announce(Set<C> negotiated) {
		this.events = true;
		return over(negotiated);
	}

	/** How many names are kept, for the tests of the bound. */
	synchronized int kept() {
		return this.registered.size() + this.withdrawn.size();
	}
}
