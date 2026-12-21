package net.minecraft.world.entity.ai.village.poi;

import java.util.Optional;
import java.util.Set;

import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Stand-in, never packaged: vanilla's point-of-interest types as the shared test mod's {@code PoiTestCompat} calls them,
 * with vanilla's private {@code register} public, as NeoForge's access transformer makes it for the compile there (Forge
 * has no access transformer for a source set to compile against; at run time the test mod's widener opens the method).
 */
public final class PoiTypes {
	private PoiTypes() {
	}

	public static Holder<PoiType> register(ResourceKey<PoiType> key, Set<BlockState> matchingStates, int maxTickets, int validRange) {
		throw new UnsupportedOperationException("A stand-in for compiling");
	}

	public static Optional<Holder<PoiType>> forState(BlockState state) {
		throw new UnsupportedOperationException("A stand-in for compiling");
	}
}
