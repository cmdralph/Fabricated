package io.github.cmdralph.fabricated.neoforge.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.commands.SuggestionBox;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.network.protocol.common.ClientCommonPacketListener;
import net.minecraft.network.protocol.game.ClientboundCommandsPacket;

/**
 * The client's command suggestions are tagged with the commands packet they came from, which Fabric API's command API
 * does to what vanilla's {@code SuggestionBox.fromPacket} returns, and reads back in {@code
 * ClientCommands.refreshCommandCompletions}. NeoForge makes them in {@code ClientCommandHandler.mergeServerCommands},
 * which never calls that method, so the refresh always found no packet. The box {@code fromPacket} returns takes the
 * merged one's dispatcher in its place. That costs one more build of the packet's command tree, which is dropped; no Fabric
 * API class is named, so without the command API the box is the merged one's twin.
 */
@Mixin(ClientCommonPacketListenerImpl.class)
abstract class ClientCommandsPacketMixin {
	@WrapOperation(method = "handleCommands", at = @At(value = "INVOKE",
			target = "Lnet/neoforged/neoforge/client/ClientCommandHandler;mergeServerCommands(Lnet/minecraft/network/protocol/common/ClientCommonPacketListener;Lnet/minecraft/network/protocol/game/ClientboundCommandsPacket;)Lnet/minecraft/commands/SuggestionBox;"))
	private SuggestionBox fabricated$tagWithPacket(ClientCommonPacketListener listener, ClientboundCommandsPacket packet, Operation<SuggestionBox> original) {
		SuggestionBox merged = original.call(listener, packet);
		SuggestionBox tagged = SuggestionBox.fromPacket(packet);
		((CommandBoxAccessor<SuggestionContext>) tagged).fabricated$setDispatcher(((CommandBoxAccessor<SuggestionContext>) merged).fabricated$getDispatcher());
		return tagged;
	}
}
