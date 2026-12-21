package io.github.cmdralph.fabricated.testmod;

import java.util.List;

import net.fabricmc.fabric.api.networking.v1.ClientboundConfigurationChannelEvents;
import net.fabricmc.fabric.api.networking.v1.ClientboundPlayChannelEvents;
import net.minecraft.resources.Identifier;

/** Fabric API's server channel events, under their names of 26.x, for {@link ChannelAnnouncementTest}. */
final class ChannelEvents {
	interface Recorder {
		void changed(Object listener, boolean register, List<Identifier> channels);
	}

	private ChannelEvents() {
	}

	static void register(Recorder recorder) {
		ClientboundPlayChannelEvents.REGISTER.register((listener, sender, server, channels) -> recorder.changed(listener, true, channels));
		ClientboundPlayChannelEvents.UNREGISTER.register((listener, sender, server, channels) -> recorder.changed(listener, false, channels));
		ClientboundConfigurationChannelEvents.REGISTER.register((listener, sender, server, channels) -> recorder.changed(listener, true, channels));
		ClientboundConfigurationChannelEvents.UNREGISTER.register((listener, sender, server, channels) -> recorder.changed(listener, false, channels));
	}
}
