package io.github.cmdralph.fabricated.forgetest;

import java.util.Set;

import net.fabricmc.api.ModInitializer;
import net.minecraft.class_1966;
import net.minecraft.core.Holder;
import net.minecraft.data.BuiltinRegistries;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FixedBiomeSource;

/**
 * A biome source's possible biomes read and replaced by a Fabric mod's own code as vanilla's set, as FrozenLib, in
 * Wilder Wild, replaces a multi-noise source's as the server is made (CORPUS-125): Forge 43 keeps a supplier of them
 * instead, so the field the mod names isn't there, and the read and the write threw {@code NoSuchFieldError}. From the
 * main entrypoint: the plains' fixed source reads the plains, and once the set is replaced with the plains and the
 * desert, the source's own {@code possibleBiomes()} gives both.
 */
public final class ForgePossibleBiomesTest implements ModInitializer {
	@Override
	public void onInitialize() {
		ForgeTestMod.run("possible biomes as vanilla's set", () -> {
			Holder<Biome> plains = BuiltinRegistries.BIOME.getHolderOrThrow(Biomes.PLAINS);
			Holder<Biome> desert = BuiltinRegistries.BIOME.getHolderOrThrow(Biomes.DESERT);
			FixedBiomeSource source = new FixedBiomeSource(plains);
			class_1966 vanilla = (class_1966) (Object) source;
			Set<?> read = vanilla.field_20643;
			vanilla.field_20643 = Set.of(plains, desert);
			Set<Holder<Biome>> after = source.possibleBiomes();
			if (read.equals(Set.of(plains)) && after.contains(plains) && after.contains(desert)) {
				ForgeTestMod.LOGGER.info("FABRICATED-TEST possible biomes as vanilla's set OK");
			} else {
				ForgeTestMod.LOGGER.warn("FABRICATED-TEST possible biomes as vanilla's set FAILED: read {}, then the source gives {}", read, after);
			}
		});
	}
}
