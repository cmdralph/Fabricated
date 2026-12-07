package io.github.cmdralph.fabricated.forgetest;

import java.util.Set;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.biome.v1.TheEndBiomes;
import net.minecraft.class_1966;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.data.BuiltinRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.biome.TheEndBiomeSource;

/**
 * A biome source's possible biomes read and replaced by a Fabric mod's own code as vanilla's set, as FrozenLib, in
 * Wilder Wild, replaces a multi-noise source's as the server is made (CORPUS-125): Forge 43 keeps a supplier of them
 * instead, so the field the mod names isn't there, and the read and the write threw {@code NoSuchFieldError}. From the
 * main entrypoint: the plains' fixed source reads the plains, and once the set is replaced with the plains and the
 * desert, the source's own {@code possibleBiomes()} gives both.
 */
public final class ForgePossibleBiomesTest implements ModInitializer {
	/** Whether {@code mixin/BiomeSourceShadowHookMixin}'s hook records its read, and what it read. */
	public static volatile boolean hooked;
	public static volatile int hookRead = -1;

	/** A source overriding {@code possibleBiomes()} to read vanilla's set, which a mod's own read gets through the bridge. */
	static final class Overriding extends FixedBiomeSource {
		Overriding(Holder<Biome> biome) {
			super(biome);
		}

		@Override
		public Set<Holder<Biome>> possibleBiomes() {
			@SuppressWarnings("unchecked")
			Set<Holder<Biome>> set = (Set<Holder<Biome>>) ((class_1966) (Object) this).field_20643;
			return set;
		}
	}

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
		// A mod's override of possibleBiomes() reading vanilla's set, and a hook at its start reading the set through a shadow:
		// the bridge reads Forge's supplier, never possibleBiomes() again (CORPUS-125).
		ForgeTestMod.run("possible biomes read where possibleBiomes() is overridden or hooked", () -> {
			Holder<Biome> plains = BuiltinRegistries.BIOME.getHolderOrThrow(Biomes.PLAINS);
			Set<Holder<Biome>> overridden = null;
			int size = -1;
			try {
				overridden = new Overriding(plains).possibleBiomes();
				hooked = true;
				hookRead = -1;
				size = new FixedBiomeSource(plains).possibleBiomes().size();
			} catch (StackOverflowError e) {
				// The bridge calling possibleBiomes() again, which reads the bridge again.
			} finally {
				hooked = false;
			}
			if (Set.of(plains).equals(overridden) && hookRead == 1 && size == 1) {
				ForgeTestMod.LOGGER.info("FABRICATED-TEST possible biomes read where possibleBiomes() is overridden or hooked OK");
			} else {
				ForgeTestMod.LOGGER.warn("FABRICATED-TEST possible biomes read where possibleBiomes() is overridden or hooked FAILED: the override read {},"
						+ " the hook {}", overridden, hookRead);
			}
		});
		// An End source's custom biomes, which Fabric API's biome module adds as the game reads the set: a read of vanilla's
		// set gives them too, as on Fabric once the game has read it.
		ForgeTestMod.run("possible biomes of an End source", () -> {
			ResourceKey<Biome> custom = ResourceKey.create(Registry.BIOME_REGISTRY, new ResourceLocation("fabricated-forge-testmod", "builtin_biome"));
			TheEndBiomes.addHighlandsBiome(custom, 1.0);
			TheEndBiomeSource end = new TheEndBiomeSource(BuiltinRegistries.BIOME);
			Set<Holder<Biome>> game = end.possibleBiomes();
			Set<?> read = ((class_1966) (Object) end).field_20643;
			// An in-place change of the set, as Fabric's field allows, and a set written, read back as it was written.
			@SuppressWarnings("unchecked")
			Set<Holder<Biome>> field = (Set<Holder<Biome>>) ((class_1966) (Object) end).field_20643;
			Holder<Biome> desert = BuiltinRegistries.BIOME.getHolderOrThrow(Biomes.DESERT);
			field.add(desert);
			boolean added = end.possibleBiomes().contains(desert);
			Set<Holder<Biome>> written = Set.of(desert);
			((class_1966) (Object) end).field_20643 = written;
			boolean same = ((class_1966) (Object) end).field_20643 == written;
			if (added && same && read.equals(game) && game.contains(BuiltinRegistries.BIOME.getHolderOrThrow(custom))) {
				ForgeTestMod.LOGGER.info("FABRICATED-TEST possible biomes of an End source OK");
			} else {
				ForgeTestMod.LOGGER.warn("FABRICATED-TEST possible biomes of an End source FAILED: read {}, where the source gives {}; added in place: {},"
						+ " read back as written: {}", read, game, added, same);
			}
		});
	}
}
