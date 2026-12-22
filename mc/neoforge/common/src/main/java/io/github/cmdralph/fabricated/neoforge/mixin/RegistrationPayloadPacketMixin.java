package io.github.cmdralph.fabricated.neoforge.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import net.fabricmc.fabric.impl.networking.RegistrationPayload;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * A packet of Fabric API's {@code RegistrationPayload}, which mods construct themselves to announce channels, carries
 * NeoForge's payload with the same channels instead (NET-20): NeoForge's codec, which casts to its own, writes it, and
 * a connection that passes packets unwritten, as to the integrated server, hands NeoForge what it reads. Exchanged as
 * the packet is made, for every way of making and sending one.
 */
@Mixin({ClientboundCustomPayloadPacket.class, ServerboundCustomPayloadPacket.class})
abstract class RegistrationPayloadPacketMixin {
	// Static: the value is taken before the record's own constructor runs.
	@ModifyVariable(method = "<init>(Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;)V", at = @At("HEAD"), argsOnly = true)
	private static CustomPacketPayload fabricated$platformRegistration(CustomPacketPayload payload) {
		return RegistrationPayload.toPlatform(payload);
	}
}
