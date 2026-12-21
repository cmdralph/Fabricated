package io.github.cmdralph.fabricated.testmod;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import net.fabricmc.fabric.api.client.networking.v1.C2SConfigurationChannelEvents;
import net.fabricmc.fabric.api.client.networking.v1.C2SPlayChannelEvents;
import net.minecraft.resources.Identifier;

/** Fabric API's client channel events, under their names of 1.21.x, for {@link ClientChannelAnnouncementTest}. */
final class ClientChannelEvents {
	private ClientChannelEvents() {
	}

	/** @param recorder receives whether channels were registered, and which */
	static void register(BiConsumer<Boolean, List<Identifier>> recorder) {
		C2SPlayChannelEvents.REGISTER.register((listener, sender, client, channels) -> recorder.accept(true, channels));
		C2SPlayChannelEvents.UNREGISTER.register((listener, sender, client, channels) -> recorder.accept(false, channels));
	}

	/** @param recorder receives the channels the configuration's REGISTER event names */
	static void registerConfiguration(Consumer<List<Identifier>> recorder) {
		C2SConfigurationChannelEvents.REGISTER.register((listener, sender, client, channels) -> recorder.accept(channels));
	}
}
