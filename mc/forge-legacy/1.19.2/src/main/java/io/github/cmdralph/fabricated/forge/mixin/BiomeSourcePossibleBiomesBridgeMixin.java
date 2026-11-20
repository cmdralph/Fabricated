package io.github.cmdralph.fabricated.forge.mixin;

import java.util.Set;
import java.util.function.Supplier;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;

import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import io.github.cmdralph.fabricated.forge.PossibleBiomesBridge;
import net.minecraft.world.level.biome.BiomeSource;

/**
 * A biome source's possible biomes as vanilla keeps them, a set, for Fabric mods' own reads and writes of the field
 * (CORPUS-125): Forge 43 keeps a supplier of them instead ({@code lazyPossibleBiomes}), and FrozenLib, in Wilder Wild,
 * replaces vanilla's set (its access widener opens the field) as the server is made, which threw
 * {@code NoSuchFieldError}. Translation points those reads and writes at this bridge ({@code PrivateFieldReads} in core),
 * named after the field's runtime name. The getter gives the set Forge's supplier gives, as vanilla's field holds it,
 * and the setter makes the supplier give the set it is handed, which the getter then gives back. Neither calls
 * {@code possibleBiomes()}, which a mod may override or hook to read the field. An End source's custom biomes go into
 * the supplier's own set as the game first reads it ({@code TheEndBiomeSourceMixin}), as Fabric API adds them to the
 * field's set on Fabric.
 */
@Mixin(BiomeSource.class)
abstract class BiomeSourcePossibleBiomesBridgeMixin implements PossibleBiomesBridge {
	@Shadow(remap = false)
	@Final
	@Mutable
	private Supplier<Set<Holder<Biome>>> lazyPossibleBiomes;

	/** Vanilla's {@code possibleBiomes}, read. */
	@Override
	public Set<Holder<Biome>> fabricated$get$f_47891_() {
		return lazyPossibleBiomes.get();
	}

	/** Vanilla's {@code possibleBiomes}, written. */
	@Override
	public void fabricated$set$f_47891_(Set<Holder<Biome>> biomes) {
		lazyPossibleBiomes = () -> biomes;
	}
}
