package io.github.cmdralph.fabricated.testmod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.modprotocol.v1.ModProtocolRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.protocol.status.ServerStatus;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;

/**
 * CI test mod part for fabric-mod-protocol-api-v1 (with Fabric API's jar only): the protocol the mod's descriptor
 * declares and the one its main entrypoint registers are in the registry and in what the server tells a client that
 * asks its status, and the registry takes none once the game's registries are frozen.
 */
public final class ModProtocolTest implements ModInitializer {
	private static final String MODULE = "fabric-mod-protocol-api-v1";
	private static final Identifier DECLARED = Identifier.fromNamespaceAndPath("fabricated_testmod", "declared");
	private static final Identifier REGISTERED = Identifier.fromNamespaceAndPath("fabricated_testmod", "registered");
	private static boolean checked;

	@Override
	public void onInitialize() {
		if (!FabricLoader.getInstance().isModLoaded(MODULE)) return;
		ModProtocolRegistry.register(REGISTERED, "Registered", "4", "");
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			if (checked) return;
			checked = true;
			TestMod.report("mod protocols", check(server), MODULE, Map.of());
		});
	}

	private static List<String> check(MinecraftServer server) {
		List<String> failed = new ArrayList<>();
		if (ModProtocolRegistry.get(DECLARED) == null) failed.add("the declared protocol isn't registered");
		else if (!ModProtocolRegistry.get(DECLARED).version().equals("1.2.3")) failed.add("the declared protocol's version is " + ModProtocolRegistry.get(DECLARED).version());
		try {
			ModProtocolRegistry.register(Identifier.fromNamespaceAndPath("fabricated_testmod", "late"), "Late", "1", "");
			failed.add("a protocol registers after the freeze");
		} catch (IllegalStateException e) {
			// As on Fabric.
		}
		JsonElement status = ServerStatus.CODEC.encodeStart(JsonOps.INSTANCE, server.getStatus()).getOrThrow();
		for (Identifier id : List.of(DECLARED, REGISTERED)) {
			if (!status.toString().contains(id.getPath())) failed.add("the server's status doesn't tell " + id + ": " + status);
		}
		return failed;
	}
}
