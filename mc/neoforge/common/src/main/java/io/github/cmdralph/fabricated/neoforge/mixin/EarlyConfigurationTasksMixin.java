package io.github.cmdralph.fabricated.neoforge.mixin;

import java.util.Queue;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.fabricmc.fabric.api.networking.v1.ServerConfigurationConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerConfigurationNetworking;
import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;

/**
 * {@code ServerConfigurationConnectionEvents.BEFORE_CONFIGURE}, as upstream documents it: before the game's own
 * configuration, which waits for the tasks the event's listeners add (NET-15). NeoForge starts the game's configuration
 * in {@code runConfiguration}, once it has negotiated its channels with the client: the event fires at its start, and
 * the method runs once the queue of their tasks is empty.
 */
@Mixin(ServerConfigurationPacketListenerImpl.class)
abstract class EarlyConfigurationTasksMixin {
	@Shadow
	@Final
	private Queue<ConfigurationTask> configurationTasks;

	@Unique
	private boolean fabricated$announced;
	/** While the tasks added before the game's configuration run. */
	@Unique
	private boolean fabricated$early;

	@Shadow
	private void runConfiguration() {
		throw new AssertionError();
	}

	@Shadow
	private void startNextTask() {
		throw new AssertionError();
	}

	@Inject(method = "runConfiguration", at = @At("HEAD"), cancellable = true)
	private void fabricated$beforeConfigure(CallbackInfo ci) {
		if (fabricated$announced) return;
		fabricated$announced = true;
		fabricated$early = true;
		ServerConfigurationPacketListenerImpl listener = (ServerConfigurationPacketListenerImpl) (Object) this;
		ServerConfigurationConnectionEvents.BEFORE_CONFIGURE.invoker().onSendConfiguration(listener, ServerConfigurationNetworking.getServer(listener));
		startNextTask();
		ci.cancel();
	}

	@Inject(method = "startNextTask", at = @At("HEAD"), cancellable = true)
	private void fabricated$configureAfterEarlyTasks(CallbackInfo ci) {
		if (!fabricated$early || !configurationTasks.isEmpty()) return;
		fabricated$early = false;
		runConfiguration();
		ci.cancel();
	}
}
