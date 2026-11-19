package io.github.cmdralph.fabricated.forge.mixin;

import java.util.Set;
import java.util.function.Supplier;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;

import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;

/**
 * A biome source's possible biomes as vanilla keeps them, a set, for Fabric mods' own reads and writes of the field
 * (CORPUS-125): Forge 43 keeps a supplier of them instead ({@code lazyPossibleBiomes}), and FrozenLib, in Wilder Wild,
 * replaces vanilla's set (its access widener opens the field) as the server is made, which threw
 * {@code NoSuchFieldError}. Translation points those reads and writes at this bridge ({@code PrivateFieldReads} in core),
 * named after the field's runtime name. The getter gives what Forge's supplier gives, as vanilla's field holds it before
 * {@code possibleBiomes()} reads it (Fabric API's biome module adds its biomes there); the setter makes Forge's supplier
 * give the set it is handed.
 */
@Mixin(BiomeSource.class)
abstract class BiomeSourcePossibleBiomesBridgeMixin {
	@Shadow(remap = false)
	@Final
	@Mutable
	private Supplier<Set<Holder<Biome>>> lazyPossibleBiomes;

	/** Vanilla's {@code possibleBiomes}, read. */
	public Set<Holder<Biome>> fabricated$get$f_47891_() {
		return lazyPossibleBiomes.get();
	}

	/** Vanilla's {@code possibleBiomes}, written. */
	public void fabricated$set$f_47891_(Set<Holder<Biome>> biomes) {
		lazyPossibleBiomes = () -> biomes;
	}
}
