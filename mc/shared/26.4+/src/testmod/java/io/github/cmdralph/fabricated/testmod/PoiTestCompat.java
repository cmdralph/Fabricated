package io.github.cmdralph.fabricated.testmod;

import java.util.Set;
import java.util.function.BooleanSupplier;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.block.Block;

/**
 * Registers {@code ObjectBuilderTest}'s point-of-interest type as Fabric mods do on Minecraft 26.4, where Fabric API has no
 * helper for it any more: through vanilla's own registration, which upstream's access widener opens.
 */
final class PoiTestCompat {
	private PoiTestCompat() {
	}

	/** @return whether the block's default state is the registered type's, to be asked once the server has started */
	static BooleanSupplier register(Identifier id, Block block) {
		Holder<PoiType> poi = PoiTypes.register(ResourceKey.create(Registries.POINT_OF_INTEREST_TYPE, id), Set.copyOf(block.getStateDefinition().getPossibleStates()), 1, 1);
		return () -> PoiTypes.forState(block.defaultBlockState()).map(holder -> holder.value() == poi.value()).orElse(false);
	}
}
