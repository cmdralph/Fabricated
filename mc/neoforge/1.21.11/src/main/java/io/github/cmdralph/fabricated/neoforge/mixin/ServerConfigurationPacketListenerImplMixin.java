package io.github.cmdralph.fabricated.neoforge.mixin;

import java.util.Queue;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import net.fabricmc.fabric.api.networking.v1.FabricServerConfigurationNetworkHandler;
import net.fabricmc.fabric.mixin.networking.accessor.ServerCommonPacketListenerImplAccessor;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;

/**
 * Fabric's configuration-task methods on the configuration listener, mapped to NeoForge: tasks join the game's task
 * queue, as upstream's do, and finish through NeoForge's {@code finishCurrentTask}, on the server thread. Adds
 * methods only.
 */
@Mixin(ServerConfigurationPacketListenerImpl.class)
abstract class ServerConfigurationPacketListenerImplMixin implements FabricServerConfigurationNetworkHandler {
	@Shadow
	@Final
	private Queue<ConfigurationTask> configurationTasks;

	@Override
	public void addTask(ConfigurationTask task) {
		configurationTasks.add(task);
	}

	@Override
	public void completeTask(ConfigurationTask.Type key) {
		ServerConfigurationPacketListenerImpl listener = (ServerConfigurationPacketListenerImpl) (Object) this;
		MinecraftServer server = ((ServerCommonPacketListenerImplAccessor) listener).getServer();
		// Fabric mods finish tasks from configuration handlers, which run on the network thread; the next task must start
		// on the server thread (vanilla's spawn preparation loads chunks).
		if (server.isSameThread()) {
			listener.finishCurrentTask(key);
		} else {
			server.execute(() -> {
				if (listener.getConnection().isConnected()) listener.finishCurrentTask(key);
			});
		}
	}
}
