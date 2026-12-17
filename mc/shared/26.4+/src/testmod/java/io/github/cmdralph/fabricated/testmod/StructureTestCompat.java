package io.github.cmdralph.fabricated.testmod;

import net.minecraft.core.HolderGetter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/** Loading a structure template, which makes one from Minecraft 26.4. */
final class StructureTestCompat {
	private StructureTestCompat() {
	}

	static StructureTemplate load(HolderGetter<Block> blocks, CompoundTag tag) {
		return StructureTemplate.load(blocks, tag);
	}
}
