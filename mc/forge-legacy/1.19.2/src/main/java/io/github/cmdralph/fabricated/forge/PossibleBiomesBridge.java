package io.github.cmdralph.fabricated.forge;

import java.util.Set;

import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;

/**
 * A biome source's possible biomes as vanilla's set, which the in-game mod's bridge gets from Forge 43's supplier and
 * sets it to give ({@code BiomeSourcePossibleBiomesBridgeMixin}, CORPUS-125), for Fabricated's own End biome hook.
 */
public interface PossibleBiomesBridge {
	Set<Holder<Biome>> fabricated$get$f_47891_();

	void fabricated$set$f_47891_(Set<Holder<Biome>> biomes);
}
