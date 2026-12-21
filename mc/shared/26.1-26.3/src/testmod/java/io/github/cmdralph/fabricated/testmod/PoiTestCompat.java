package io.github.cmdralph.fabricated.testmod;

import java.util.function.BooleanSupplier;

import net.fabricmc.fabric.api.object.builder.v1.world.poi.PoiHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.block.Block;

/** Registers {@code ObjectBuilderTest}'s point-of-interest type through Fabric API's helper, which Minecraft 26.3 and before have. */
final class PoiTestCompat {
	private PoiTestCompat() {
	}

	/** @return whether the block's default state is the registered type's, to be asked once the server has started */
	static BooleanSupplier register(Identifier id, Block block) {
		PoiType poi = PoiHelper.register(id, 1, 1, block);
		return () -> PoiTypes.forState(block.defaultBlockState()).map(holder -> holder.value() == poi).orElse(false);
	}
}
