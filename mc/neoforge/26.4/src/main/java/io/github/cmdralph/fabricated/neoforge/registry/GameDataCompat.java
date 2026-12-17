package io.github.cmdralph.fabricated.neoforge.registry;

import java.util.Map;

import io.github.cmdralph.fabricated.neoforge.GameCompat;
import io.github.cmdralph.fabricated.neoforge.mixin.RegistryManagerInvoker;
import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.registries.RegistryManager;

/**
 * What NeoForge's {@code GameData} offers the versions before 26.4, which moved it into {@code RegistryManager} and made
 * most of it private: the shared sources name {@code GameData}, and this stands in for it ({@code renamed_classes}).
 * Opens and freezes the built-in registries for Fabric's initializers on a client, as NeoForge's registration does for
 * a server's.
 */
public final class GameDataCompat {
	private GameDataCompat() {
	}

	/**
	 * Opens the registries for Fabric's initializers on a client, which run after NeoForge's registration: the built-in
	 * registries, the root that holds them, and the client's own, which Fabric API's client builder adds to. Only a
	 * client calls it.
	 */
	public static void unfreezeData() {
		RegistryManagerInvoker.fabricated$unfreezeRegistries(BuiltInRegistries.REGISTRY);
		GameCompat.unfreeze((MappedRegistry<?>) BuiltInRegistries.REGISTRY);
		ClientRegistryFreezes.unfreeze();
	}

	/**
	 * Freezes them as NeoForge's registration does, and renews the snapshot of them it restores on leaving a server (what
	 * {@code GameData.freezeData} did in one step).
	 */
	public static void freezeData() {
		RegistryManagerInvoker.fabricated$freezeRegistries(BuiltInRegistries.REGISTRY);
		((MappedRegistry<?>) BuiltInRegistries.REGISTRY).freeze();
		ClientRegistryFreezes.freeze();
		RegistryManagerInvoker.fabricated$snapshotSyncedRegistries();
	}

	/** The point-of-interest type of each block state, which vanilla's {@code PoiTypes} fills. */
	public static Map<BlockState, Holder<PoiType>> getBlockStatePointOfInterestTypeMap() {
		return RegistryManager.getBlockStatePointOfInterestTypeMap();
	}
}
