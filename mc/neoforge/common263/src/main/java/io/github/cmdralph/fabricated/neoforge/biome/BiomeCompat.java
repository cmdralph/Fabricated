package io.github.cmdralph.fabricated.neoforge.biome;

import com.mojang.serialization.MapCodec;

import net.fabricmc.fabric.api.biome.v1.ModificationPhase;
import net.fabricmc.fabric.impl.biome.modification.BiomeModificationImpl;
import net.fabricmc.fabric.impl.biome.modification.data.BiomeModifiersImpl;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.biome.Biome;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.world.BiomeModifier;
import net.neoforged.neoforge.common.world.ModifiableBiomeInfo;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import net.neoforged.neoforge.registries.RegisterEvent;

/**
 * Native fabric-biome-api-v1 on 26.3 and later (BIOME-1): Fabric's biome modifications run as a NeoForge biome modifier,
 * which Fabricated's data pack declares ({@code data/fabricated/neoforge/biome_modifier/fabric_biome_api.json});
 * NeoForge applies it to each biome as the server starts, phase by phase, as it does its own. Fabric's phases map onto
 * NeoForge's: additions, removals, replacements, then post-processing after everything. The modifiers Fabric's data
 * packs declare ({@code fabric:biome_modifier}) are part of the same list, so they run in that one modifier,
 * in Fabric's order, and each applies once.
 */
public final class BiomeCompat {
	/** False when another mod provides fabric-biome-api-v1, and applies Fabric's modifications itself. */
	private static volatile boolean modifies;
	/** Whether the module's own initializer (its data-driven modifier types and registry) ran. */
	private static boolean initialized;

	private BiomeCompat() {
	}

	/**
	 * @param modifies whether the modifier applies Fabric's modifications; it is registered either way, as Fabricated's
	 *                 data pack declares it
	 */
	public static void register(IEventBus modBus, boolean modifies) {
		BiomeCompat.modifies = modifies;
		// The module's initializer registers its data-pack registry of modifiers, which NeoForge's registries accept once
		// it has posted its new-registry events: before the first RegisterEvent, as Fabric's initializers run.
		if (modifies) modBus.addListener(EventPriority.HIGHEST, RegisterEvent.class, event -> initialize());
		modBus.addListener(RegisterEvent.class, event -> event.register(NeoForgeRegistries.Keys.BIOME_MODIFIER_SERIALIZERS,
				helper -> helper.register(Identifier.fromNamespaceAndPath("fabricated", "fabric_biome_api"), FabricBiomeModifier.CODEC)));
	}

	private static synchronized void initialize() {
		if (initialized) return;
		initialized = true;
		new BiomeModifiersImpl().onInitialize();
	}

	private enum FabricBiomeModifier implements BiomeModifier {
		INSTANCE;

		static final MapCodec<FabricBiomeModifier> CODEC = MapCodec.unit(INSTANCE);

		@Override
		public void modify(RegistryAccess registries, Holder<Biome> biome, Phase phase, ModifiableBiomeInfo.BiomeInfo.Builder builder) {
			ModificationPhase fabricPhase = switch (phase) {
				case BEFORE_EVERYTHING -> null;
				case ADD -> ModificationPhase.ADDITIONS;
				case REMOVE -> ModificationPhase.REMOVALS;
				case MODIFY -> ModificationPhase.REPLACEMENTS;
				case AFTER_EVERYTHING -> ModificationPhase.POST_PROCESSING;
			};
			if (fabricPhase != null && modifies) BiomeModificationImpl.INSTANCE.modify(registries, biome, fabricPhase, builder);
		}

		@Override
		public MapCodec<? extends BiomeModifier> codec() {
			return CODEC;
		}
	}
}
