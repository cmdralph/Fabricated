package io.github.cmdralph.fabricated.testmod;

import java.util.List;
import java.util.function.BiConsumer;

import net.fabricmc.fabric.api.client.networking.v1.C2SPlayChannelEvents;
import net.minecraft.resources.Identifier;

/** Fabric API's client play channel events, under their names of 1.21.x, for {@link ClientChannelAnnouncementTest}. */
final class ClientChannelEvents {
	private ClientChannelEvents() {
	}

	/** @param recorder receives whether channels were registered, and which */
	static void register(BiConsumer<Boolean, List<Identifier>> recorder) {
		C2SPlayChannelEvents.REGISTER.register((listener, sender, client, channels) -> recorder.accept(true, channels));
		C2SPlayChannelEvents.UNREGISTER.register((listener, sender, client, channels) -> recorder.accept(false, channels));
	}
}
