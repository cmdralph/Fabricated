package io.github.cmdralph.fabricated.forgetest;

import net.fabricmc.api.ModInitializer;
import net.minecraft.core.Registry;
import net.minecraft.data.BuiltinRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.BiomeSpecialEffects;
import net.minecraft.world.level.biome.MobSpawnSettings;

/**
 * A biome a Fabric mod registers into 1.19.2's built-in biome registry from its main entrypoint, as BCLib's biome API
 * registers BetterNether's and BetterEnd's (CORPUS-119): Forge 43 manages that registry, which lives under the built-in
 * registries' root rather than vanilla's, and locked it while the Fabric mods' main entrypoints ran.
 */
public final class ForgeBuiltinBiomeTest implements ModInitializer {
	@Override
	public void onInitialize() {
		ForgeTestMod.run("built-in biome registration", () -> {
			ResourceLocation id = new ResourceLocation(ForgeTestMod.NAMESPACE, "builtin_biome");
			Biome biome = new Biome.BiomeBuilder()
					.precipitation(Biome.Precipitation.NONE)
					.temperature(0.5F)
					.downfall(0.5F)
					.specialEffects(new BiomeSpecialEffects.Builder().fogColor(0xC0D8FF).waterColor(0x3F76E4).waterFogColor(0x050533).skyColor(0x77ADFF).build())
					.mobSpawnSettings(MobSpawnSettings.EMPTY)
					.generationSettings(BiomeGenerationSettings.EMPTY)
					.build();
			Registry.register(BuiltinRegistries.BIOME, id, biome);
			if (BuiltinRegistries.BIOME.get(id) == biome) {
				ForgeTestMod.LOGGER.info("FABRICATED-TEST built-in biome registered OK");
			} else {
				ForgeTestMod.LOGGER.warn("FABRICATED-TEST built-in biome registered FAILED: the registry holds {}", BuiltinRegistries.BIOME.get(id));
			}
		});
	}
}
