package io.github.cmdralph.fabricated.testmod;

import java.util.List;

import net.fabricmc.fabric.api.networking.v1.S2CConfigurationChannelEvents;
import net.fabricmc.fabric.api.networking.v1.S2CPlayChannelEvents;
import net.minecraft.resources.Identifier;

/** Fabric API's server channel events, under their names of 1.21.x, for {@link ChannelAnnouncementTest}. */
final class ChannelEvents {
	interface Recorder {
		void changed(Object listener, boolean register, List<Identifier> channels);
	}

	private ChannelEvents() {
	}

	static void register(Recorder recorder) {
		S2CPlayChannelEvents.REGISTER.register((listener, sender, server, channels) -> recorder.changed(listener, true, channels));
		S2CPlayChannelEvents.UNREGISTER.register((listener, sender, server, channels) -> recorder.changed(listener, false, channels));
		S2CConfigurationChannelEvents.REGISTER.register((listener, sender, server, channels) -> recorder.changed(listener, true, channels));
		S2CConfigurationChannelEvents.UNREGISTER.register((listener, sender, server, channels) -> recorder.changed(listener, false, channels));
	}
}
