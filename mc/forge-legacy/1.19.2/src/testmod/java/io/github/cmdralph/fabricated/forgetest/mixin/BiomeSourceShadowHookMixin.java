package io.github.cmdralph.fabricated.forgetest.mixin;

import java.util.Set;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import io.github.cmdralph.fabricated.forgetest.ForgePossibleBiomesTest;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;

/**
 * A hook at the start of {@code possibleBiomes()} reading vanilla's set through a {@code @Shadow}, as Fabric API 0.77's
 * End biome hook does upstream: the shadow reads through the in-game mod's bridge (CORPUS-123), which must not call
 * {@code possibleBiomes()} again ({@code ForgePossibleBiomesTest}).
 */
@Mixin(BiomeSource.class)
abstract class BiomeSourceShadowHookMixin {
	@Shadow(remap = false)
	@Final
	private Set<Holder<Biome>> field_20643;

	@Inject(method = "possibleBiomes", at = @At("HEAD"))
	private void fabricatedForgeTest$read(CallbackInfoReturnable<Set<Holder<Biome>>> cir) {
		if (ForgePossibleBiomesTest.hooked) ForgePossibleBiomesTest.hookRead = field_20643.size();
	}
}
