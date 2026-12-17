package io.github.cmdralph.fabricated.forgetest.mixin;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import io.github.cmdralph.fabricated.forgetest.ForgeParticleShadowClient;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.ParticleProvider;

/**
 * A {@code @Shadow} of vanilla's particle providers by raw id, read and put into as Friends and Foes' mixin does
 * ({@code ForgeParticleShadowClient}, CORPUS-123). The field is vanilla's, by its Intermediary name, as the mod's jar
 * names it: Forge's game this compiles against keeps the providers by the type's id.
 */
@Mixin(ParticleEngine.class)
abstract class ParticleEngineProvidersShadowMixin implements ForgeParticleShadowClient.Providers {
	@Shadow(remap = false)
	@Final
	private Int2ObjectMap<ParticleProvider<?>> field_3835;

	@Override
	public ParticleProvider<?> fabricatedForgeTest$provider(int rawId) {
		return field_3835.get(rawId);
	}

	@Override
	public void fabricatedForgeTest$putProvider(int rawId, ParticleProvider<?> provider) {
		field_3835.put(rawId, provider);
	}
}
