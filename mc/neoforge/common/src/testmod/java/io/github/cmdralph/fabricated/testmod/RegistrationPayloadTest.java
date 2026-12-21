package io.github.cmdralph.fabricated.testmod;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import io.netty.buffer.Unpooled;

import io.github.cmdralph.fabricated.api.FabricApiModule;
import io.github.cmdralph.fabricated.api.Fabricated;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.impl.networking.RegistrationPayload;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.network.connection.ConnectionType;

/**
 * CI test mod part for Fabric API's {@code RegistrationPayload} (NET-18), which mods build themselves to announce
 * channels, as PolyPlus does as the client joins: a packet Fabric's sender makes of it is written by NeoForge's codec as
 * the game's own register packet, its channels in the order the mod gave.
 */
public final class RegistrationPayloadTest implements ModInitializer {
	private static final String MODULE = "fabric-networking-api-v1";
	private static final List<Identifier> CHANNELS = List.of(TestMod.id("second"), TestMod.id("first"), TestMod.id("third"));

	@Override
	public void onInitialize() {
		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			boolean own = Fabricated.get().flatMap(api -> api.fabricApiModule(MODULE)).map(module -> module.status() == FabricApiModule.Status.NATIVE).orElse(false);
			if (!own) {
				TestMod.LOGGER.info("FABRICATED-TEST registration payload SKIPPED: {} is another mod's, with its own payload", MODULE);
				return;
			}
			List<String> failed = new ArrayList<>();
			check(server, RegistrationPayload.REGISTER, "minecraft:register", failed);
			check(server, RegistrationPayload.UNREGISTER, "minecraft:unregister", failed);
			TestMod.report("registration payload", failed, MODULE, Map.of());
		});
	}

	private static void check(MinecraftServer server, CustomPacketPayload.Type<RegistrationPayload> type, String channel, List<String> failed) {
		RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), server.registryAccess(), ConnectionType.NEOFORGE);
		try {
			PacketSender sender = ServerPlayNetworking.getSender(TestPlatform.chatPlayer(server.overworld()));
			ClientboundCustomPayloadPacket.GAMEPLAY_STREAM_CODEC.encode(buf, (ClientboundCustomPayloadPacket) sender.createPacket(new RegistrationPayload(type, CHANNELS)));
			String id = buf.readUtf();
			String channels = buf.toString(StandardCharsets.US_ASCII);
			if (!id.equals(channel)) failed.add("the packet's channel is " + id + ", not " + channel);
			String expected = String.join("\0", CHANNELS.stream().map(Identifier::toString).toList());
			// NeoForge ends each channel with the separator, Fabric API separates them: both read either.
			if (!channels.equals(expected) && !channels.equals(expected + '\0')) failed.add(channel + " names " + channels.replace('\0', ' ') + ", not " + CHANNELS);
		} catch (RuntimeException e) {
			TestMod.LOGGER.error("The packet of {} can't be written", channel, e);
			failed.add(channel + ": " + e);
		} finally {
			buf.release();
		}
	}
}
