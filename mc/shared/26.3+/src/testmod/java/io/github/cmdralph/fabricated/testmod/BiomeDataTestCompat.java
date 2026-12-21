package io.github.cmdralph.fabricated.testmod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import net.fabricmc.fabric.api.biome.v1.data.BiomeModifier;
import net.fabricmc.fabric.api.biome.v1.data.BiomeModifiers;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.MobSpawnSettings;

/**
 * What {@link BiomeTest} checks of data-driven biome modifiers (Fabric API 0.169 on Minecraft 26.3 and 26.4): the test mod's data pack adds goats to plains
 * ({@code fabric:add_spawns}) and holds a second modifier, adding parrots, that a failing load condition turns off.
 * The goat spawn must be there exactly once (the modifier applies once, not once per NeoForge phase or per registry
 * load) and the parrot spawn not at all; without fabric-resource-conditions-api-v1 nothing reads the condition, and the
 * parrot spawn is there once too.
 */
final class BiomeDataTestCompat {
	private static final ResourceKey<BiomeModifier> ENABLED = ResourceKey.create(BiomeModifiers.REGISTRY_KEY, Identifier.fromNamespaceAndPath("fabricated_testmod", "goats_in_plains"));
	private static final ResourceKey<BiomeModifier> DISABLED = ResourceKey.create(BiomeModifiers.REGISTRY_KEY, Identifier.fromNamespaceAndPath("fabricated_testmod", "parrots_in_plains"));

	private BiomeDataTestCompat() {
	}

	static void check(MinecraftServer server) {
		List<String> failed = new ArrayList<>();
		var modifiers = server.registryAccess().lookupOrThrow(BiomeModifiers.REGISTRY_KEY);
		if (!modifiers.containsKey(ENABLED)) failed.add("modifier_loaded");
		// Without Fabric API's load conditions the key says nothing, and the modifier loads.
		boolean conditions = FabricLoader.getInstance().isModLoaded("fabric-resource-conditions-api-v1");
		if (modifiers.containsKey(DISABLED) == conditions) failed.add(conditions ? "condition_ignored" : "unconditioned_modifier_missing");

		Biome plains = server.registryAccess().lookupOrThrow(Registries.BIOME).getValueOrThrow(Biomes.PLAINS);
		WeightedList<MobSpawnSettings.SpawnerData> creatures = plains.getAttributes()
				.applyModifier(EnvironmentAttributes.NATURAL_MOB_SPAWNS, EnvironmentAttributes.NATURAL_MOB_SPAWNS.defaultValue())
				.getMobsInCategory(MobCategory.CREATURE);
		long goats = spawns(creatures, EntityTypes.GOAT);
		if (goats != 1) failed.add("goat_spawns " + goats);
		long parrots = spawns(creatures, EntityTypes.PARROT);
		if (parrots != (conditions ? 0 : 1)) failed.add("parrot_spawns " + parrots);
		TestMod.report("biome data modifiers", failed, "fabric-biome-api-v1", Map.of());
	}

	private static long spawns(WeightedList<MobSpawnSettings.SpawnerData> creatures, EntityType<?> type) {
		return creatures == null ? 0 : creatures.unwrap().stream().filter(spawn -> spawn.value().type() == type).count();
	}
}
