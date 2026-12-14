package io.github.cmdralph.fabricated.testmod;

import net.minecraft.core.HolderGetter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/** Loading a structure template, which fills a new one up to Minecraft 26.3. */
final class StructureTestCompat {
	private StructureTestCompat() {
	}

	static StructureTemplate load(HolderGetter<Block> blocks, CompoundTag tag) {
		StructureTemplate template = new StructureTemplate();
		template.load(blocks, tag);
		return template;
	}
}
