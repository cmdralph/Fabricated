package io.github.cmdralph.fabricated.neoforge.mixin.client;

import java.util.Map;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import io.github.cmdralph.fabricated.neoforge.particle.FabricParticleProviders;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleResources;
import net.minecraft.core.particles.ParticleType;

/**
 * Registers the particle providers Fabric mods gave {@code fabric-particles-v1} where the particle resources look every
 * particle type's provider up, as upstream's mixin on the same method does (see {@link FabricParticleProviders}).
 */
@Mixin(ParticleResources.class)
abstract class ParticleResourcesMixin {
	@Inject(method = "buildProviderLookup", at = @At("HEAD"))
	private static void fabricated$registerFabricProviders(CallbackInfoReturnable<Map<ParticleType<?>, ParticleProvider<?>>> cir) {
		FabricParticleProviders.register();
	}
}
