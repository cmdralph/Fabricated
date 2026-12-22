package io.github.cmdralph.fabricated.earlytest;

import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.Registry;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;

/**
 * What a Fabric mod does before Forge opens its registries, here from the pre-launch entrypoint, and that the registries
 * are closed again once the server has started. A server's registries are frozen at pre-launch with or without Fabric
 * API, so this mod is in a run of each (ci/runs.tsv's server and server-no-fabric-api). It depends on nothing but the
 * game.
 */
public class EarlyContentTest implements PreLaunchEntrypoint {
	@Override
	public void onPreLaunch() {
		registryWrite();
		content();
		EarlyNames.onServerStarted(EarlyContentTest::lateWrites);
	}

	/** REG-16: an entry in a vanilla registry Forge doesn't manage. */
	private static void registryWrite() {
		try {
			var id = EarlyNames.id("stat");
			Registry.register(BuiltInRegistries.CUSTOM_STAT, id, id);
			boolean found = id.equals(BuiltInRegistries.CUSTOM_STAT.getKey(id));
			report("pre-launch registry write", found ? "OK" : "FAILED: not in the registry");
		} catch (RuntimeException e) {
			report("pre-launch registry write", "FAILED: " + e);
		}
	}

	/** REG-15: a block and an item built (each takes its intrusive holder in its constructor) and registered. */
	private static void content() {
		try {
			var id = EarlyNames.id("content");
			Block block = new Block(EarlyNames.block(id));
			Item item = new Item(EarlyNames.item(id));
			Registry.register(BuiltInRegistries.BLOCK, id, block);
			Registry.register(BuiltInRegistries.ITEM, id, item);
			boolean found = BuiltInRegistries.BLOCK.getKey(block).equals(id) && BuiltInRegistries.ITEM.getKey(item).equals(id);
			report("pre-launch content", found ? "OK" : "FAILED: not in the registries");
		} catch (RuntimeException e) {
			report("pre-launch content", "FAILED: " + e);
		}
	}

	/** The same two writes once the server has started: refused, as the registries closed after the main entrypoints. */
	private static void lateWrites() {
		var id = EarlyNames.id("late");
		String stat = outcome(() -> Registry.register(BuiltInRegistries.CUSTOM_STAT, id, id));
		String block = outcome(() -> new Block(EarlyNames.block(id)));
		// Newer Forge names the registry between the words when it refuses a block.
		boolean refused = stat.contains("already frozen") && block.contains("already frozen");
		report("late registry write refused", refused ? "OK" : "FAILED: a custom stat: " + stat + "; a block: " + block);
	}

	private static String outcome(Runnable write) {
		try {
			write.run();
			return "accepted";
		} catch (RuntimeException e) {
			return e.toString();
		}
	}

	private static void report(String check, String result) {
		System.out.println("FABRICATED-TEST " + check + " " + result);
	}
}
