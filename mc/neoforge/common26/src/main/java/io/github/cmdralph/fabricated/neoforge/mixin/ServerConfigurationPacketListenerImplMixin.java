package io.github.cmdralph.fabricated.neoforge.mixin;

import java.util.Queue;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.fabricmc.fabric.api.networking.v1.FabricServerConfigurationPacketListenerImpl;
import net.fabricmc.fabric.impl.networking.server.ServerNetworkingImpl;
import net.fabricmc.fabric.mixin.networking.accessor.ServerCommonPacketListenerImplAccessor;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.BrandPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;

/**
 * Fabric's configuration-task methods on the configuration listener, mapped to NeoForge: tasks join the game's task
 * queue, as upstream's do, and finish through NeoForge's {@code finishCurrentTask}, on the server thread. Keeps the
 * client's brand for upstream's internals, which fabric-mod-protocol-api-v1 reads it from (LOADER-7).
 */
@Mixin(ServerConfigurationPacketListenerImpl.class)
abstract class ServerConfigurationPacketListenerImplMixin implements FabricServerConfigurationPacketListenerImpl {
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

	@Inject(method = "handleCustomPayload", at = @At("HEAD"))
	private void fabricated$readBrand(ServerboundCustomPayloadPacket packet, CallbackInfo ci) {
		if (packet.payload() instanceof BrandPayload payload) {
			ServerNetworkingImpl.getAddon((ServerConfigurationPacketListenerImpl) (Object) this).setClientBrand(payload.brand());
		}
	}
}
